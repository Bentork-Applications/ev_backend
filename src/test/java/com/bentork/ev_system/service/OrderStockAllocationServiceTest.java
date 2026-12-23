package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.FulfillShortageRequestDTO;
import com.bentork.ev_system.dto.response.OrderStockRequirementResponseDTO;
import com.bentork.ev_system.dto.response.ProductShortageSummaryDTO;
import com.bentork.ev_system.enums.MaterialOutSourceType;
import com.bentork.ev_system.enums.StockAllocationStatus;
import com.bentork.ev_system.enums.StockTransactionType;
import com.bentork.ev_system.model.MaterialOut;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderItem;
import com.bentork.ev_system.model.OrderStockRequirement;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.StockLedger;
import com.bentork.ev_system.repository.OrderItemRepository;
import com.bentork.ev_system.repository.OrderStockRequirementRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;
import com.bentork.ev_system.service.interfaces.IAdminNotificationService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderStockAllocationServiceTest {

    @Mock
    private OrderStockRequirementRepository requirementRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private StockLedgerRepository stockLedgerRepository;
    @Mock
    private InventoryStockService inventoryStockService;
    @Mock
    private MaterialOutService materialOutService;
    @Mock
    private IAdminNotificationService adminNotificationService;

    private OrderStockAllocationService allocationService;

    @BeforeEach
    void setUp() {
        allocationService = new OrderStockAllocationService(
                requirementRepository,
                orderItemRepository,
                productRepository,
                stockLedgerRepository,
                inventoryStockService,
                materialOutService,
                adminNotificationService);
    }

    private Product bmsBattery() {
        Product p = new Product();
        p.setId(7L);
        p.setName("BMS Battery");
        p.setBarcode("BMS-007");
        p.setCategory("Battery");
        p.setActive(true);
        return p;
    }

    private Order orderWithItem(Long orderId, String orderNumber, Long itemId, Product product, String details, int qty) {
        Order order = new Order();
        order.setId(orderId);
        order.setOrderNumber(orderNumber);
        order.setCustomerName("Acme Fleet");
        OrderItem item = new OrderItem(order, details, qty);
        item.setId(itemId);
        item.setProduct(product);
        order.setOrderItems(List.of(item));
        return order;
    }

    @Test
    @DisplayName("In stock (50 BMS Battery, order 10) auto-deducts 10 via ORDER_AUTO and records DEDUCTED")
    void testAllocateForOrder_InStockAutoDeducts() {
        Product bms = bmsBattery();
        Order order = orderWithItem(1L, "ORD-20261223-0001", 101L, bms, "BMS Battery", 10);

        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(50);
        when(requirementRepository.findByOrderItemId(101L)).thenReturn(Optional.empty());
        MaterialOut mo = new MaterialOut();
        mo.setId(55L);
        when(materialOutService.createMaterialOutWithLockedProduct(
                eq(bms), eq(10), eq(50), eq(MaterialOutSourceType.ORDER_AUTO), eq(true),
                anyString(), eq("Acme Fleet"), eq("sales@bentork.com"), anyString(),
                eq(order), eq(order.getOrderItems().get(0)), eq("ORDER_AUTO:101")))
                .thenReturn(mo);
        when(requirementRepository.save(any(OrderStockRequirement.class))).thenAnswer(inv -> inv.getArgument(0));

        List<OrderStockRequirement> result = allocationService.allocateForOrder(order, "sales@bentork.com");
        assertEquals(1, result.size());
        OrderStockRequirement req = result.get(0);
        assertEquals(StockAllocationStatus.DEDUCTED, req.getStatus());
        assertEquals(50, req.getAvailableAtCheck());
        assertEquals(10, req.getDeductedQuantity());
        assertEquals(0, req.getShortageQuantity());
        assertEquals(55L, req.getLastMaterialOutId());
        assertTrue(req.getNotes().contains("Remaining stock: 40"));
        verify(adminNotificationService, never()).notifyScmAdminsOfStockShortage(any(), any());
    }

    @Test
    @DisplayName("Out of stock (0 BMS Battery, order 10) records SHORTAGE for 10 and notifies SCM admins")
    void testAllocateForOrder_OutOfStockRecordsShortage() {
        Product bms = bmsBattery();
        Order order = orderWithItem(2L, "ORD-20261223-0002", 102L, bms, "BMS Battery", 10);

        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(0);
        when(requirementRepository.findByOrderItemId(102L)).thenReturn(Optional.empty());
        when(requirementRepository.save(any(OrderStockRequirement.class))).thenAnswer(inv -> inv.getArgument(0));

        List<OrderStockRequirement> result = allocationService.allocateForOrder(order, "sales@bentork.com");
        assertEquals(1, result.size());
        OrderStockRequirement req = result.get(0);
        assertEquals(StockAllocationStatus.SHORTAGE, req.getStatus());
        assertEquals(0, req.getDeductedQuantity());
        assertEquals(10, req.getShortageQuantity());
        assertTrue(req.getNotes().contains("Need 10 BMS Battery for upcoming order ORD-20261223-0002"));
        verify(materialOutService, never()).createMaterialOutWithLockedProduct(
                any(), anyInt(), anyInt(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), any());
        verify(adminNotificationService).notifyScmAdminsOfStockShortage(eq(order), anyList());
    }

    @Test
    @DisplayName("Partial stock (4 available, order 10) uses all-or-nothing: deducts 0 and keeps full 10 shortage invariant")
    void testAllocateForOrder_PartialStockAllOrNothing() {
        Product bms = bmsBattery();
        Order order = orderWithItem(3L, "ORD-20261223-0003", 103L, bms, "BMS Battery", 10);

        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(4);
        when(requirementRepository.findByOrderItemId(103L)).thenReturn(Optional.empty());
        when(requirementRepository.save(any(OrderStockRequirement.class))).thenAnswer(inv -> inv.getArgument(0));

        OrderStockRequirement req = allocationService.allocateForOrder(order, "sales@bentork.com").get(0);
        assertEquals(StockAllocationStatus.SHORTAGE, req.getStatus());
        assertEquals(4, req.getAvailableAtCheck());
        assertEquals(0, req.getDeductedQuantity());
        assertEquals(10, req.getShortageQuantity());
        assertTrue(req.getNotes().contains("Deficit: 6"));
        verify(materialOutService, never()).createMaterialOutWithLockedProduct(
                any(), anyInt(), anyInt(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), any());

        // Check summary computes recommendedPurchaseQuantity = totalShortage(10) - currentStock(4) = 6
        when(requirementRepository.findByStatusInOrderByCreatedAtAsc(any()))
                .thenReturn(List.of(req));
        when(stockLedgerRepository.getAllAvailableStocks())
                .thenReturn(List.<Object[]>of(new Object[]{7L, 4L}));

        List<ProductShortageSummaryDTO> summaries = allocationService.getShortageSummaryByProduct();
        assertEquals(1, summaries.size());
        assertEquals(10, summaries.get(0).getTotalShortageQuantity());
        assertEquals(4, summaries.get(0).getCurrentAvailableStock());
        assertEquals(6, summaries.get(0).getRecommendedPurchaseQuantity());
    }

    @Test
    @DisplayName("Duplicate productId lines in one order track running remaining stock inside transaction")
    void testAllocateForOrder_DuplicateProductLines() {
        Product bms = bmsBattery();
        Order order = new Order();
        order.setId(4L);
        order.setOrderNumber("ORD-20261223-0004");
        order.setCustomerName("Acme Fleet");
        OrderItem item1 = new OrderItem(order, "BMS Battery", 6);
        item1.setId(201L);
        item1.setProduct(bms);
        OrderItem item2 = new OrderItem(order, "BMS Battery", 6);
        item2.setId(202L);
        item2.setProduct(bms);
        order.setOrderItems(List.of(item1, item2));

        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(10);
        when(requirementRepository.findByOrderItemId(anyLong())).thenReturn(Optional.empty());
        MaterialOut mo = new MaterialOut();
        mo.setId(88L);
        when(materialOutService.createMaterialOutWithLockedProduct(
                eq(bms), eq(6), eq(10), eq(MaterialOutSourceType.ORDER_AUTO), eq(true),
                anyString(), anyString(), anyString(), anyString(), eq(order), eq(item1), eq("ORDER_AUTO:201")))
                .thenReturn(mo);
        when(requirementRepository.save(any(OrderStockRequirement.class))).thenAnswer(inv -> inv.getArgument(0));

        List<OrderStockRequirement> results = allocationService.allocateForOrder(order, "sales@bentork.com");
        assertEquals(StockAllocationStatus.DEDUCTED, results.get(0).getStatus());
        assertEquals(StockAllocationStatus.SHORTAGE, results.get(1).getStatus());
        assertEquals(4, results.get(1).getAvailableAtCheck());
        assertEquals(6, results.get(1).getShortageQuantity());
        verify(productRepository, times(1)).findByIdWithLock(7L);
        verify(adminNotificationService, times(1)).notifyScmAdminsOfStockShortage(eq(order), anyList());
    }

    @Test
    @DisplayName("Idempotency skips already DEDUCTED item; unlinked item records UNLINKED")
    void testAllocateForOrder_IdempotentAndUnlinked() {
        Product bms = bmsBattery();
        Order order = new Order();
        order.setId(5L);
        order.setOrderNumber("ORD-20261223-0005");
        OrderItem deductedItem = new OrderItem(order, "BMS Battery", 5);
        deductedItem.setId(301L);
        deductedItem.setProduct(bms);
        OrderItem unlinkedItem = new OrderItem(order, "Legacy Custom Pack", 2);
        unlinkedItem.setId(302L);
        unlinkedItem.setProduct(null);
        order.setOrderItems(List.of(deductedItem, unlinkedItem));

        OrderStockRequirement already = new OrderStockRequirement();
        already.setOrderItemId(301L);
        already.setStatus(StockAllocationStatus.DEDUCTED);
        already.setDeductedQuantity(5);

        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(20);
        when(requirementRepository.findByOrderItemId(301L)).thenReturn(Optional.of(already));
        when(requirementRepository.findByOrderItemId(302L)).thenReturn(Optional.empty());
        when(requirementRepository.save(any(OrderStockRequirement.class))).thenAnswer(inv -> inv.getArgument(0));

        List<OrderStockRequirement> results = allocationService.allocateForOrder(order, "sales@bentork.com");
        assertEquals(StockAllocationStatus.DEDUCTED, results.get(0).getStatus());
        assertEquals(StockAllocationStatus.UNLINKED, results.get(1).getStatus());
        verify(materialOutService, never()).createMaterialOutWithLockedProduct(
                any(), anyInt(), anyInt(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("reverseAllocationsForOrder appends ADJUSTMENT(+qty) ledger entry and marks requirement REVERSED")
    void testReverseAllocationsForOrder() {
        Product bms = bmsBattery();
        Order order = orderWithItem(6L, "ORD-20261223-0006", 401L, bms, "BMS Battery", 10);

        OrderStockRequirement req = new OrderStockRequirement();
        req.setOrder(order);
        req.setOrderNumber(order.getOrderNumber());
        req.setOrderItemId(401L);
        req.setProduct(bms);
        req.setDeductedQuantity(10);
        req.setShortageQuantity(0);
        req.setStatus(StockAllocationStatus.DEDUCTED);

        when(requirementRepository.findByOrderIdOrderByIdAsc(6L)).thenReturn(List.of(req));
        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));

        allocationService.reverseAllocationsForOrder(order, "scm@bentork.com", "Customer cancelled");

        ArgumentCaptor<StockLedger> ledgerCaptor = ArgumentCaptor.forClass(StockLedger.class);
        verify(stockLedgerRepository).save(ledgerCaptor.capture());
        assertEquals(StockTransactionType.ADJUSTMENT, ledgerCaptor.getValue().getTransactionType());
        assertEquals(10, ledgerCaptor.getValue().getQuantity());
        assertEquals(StockAllocationStatus.REVERSED, req.getStatus());
        assertEquals(0, req.getDeductedQuantity());
        assertEquals(0, req.getShortageQuantity());
    }

    @Test
    @DisplayName("fulfillShortage supports partial then full fulfillment and rejects over-fulfillment")
    void testFulfillShortage() {
        Product bms = bmsBattery();
        Order order = orderWithItem(7L, "ORD-20261223-0007", 501L, bms, "BMS Battery", 10);

        OrderStockRequirement req = new OrderStockRequirement();
        req.setId(90L);
        req.setOrder(order);
        req.setOrderNumber(order.getOrderNumber());
        req.setOrderItemId(501L);
        req.setProduct(bms);
        req.setProductDetails("BMS Battery");
        req.setRequiredQuantity(10);
        req.setAvailableAtCheck(0);
        req.setDeductedQuantity(0);
        req.setShortageQuantity(10);
        req.setStatus(StockAllocationStatus.SHORTAGE);

        when(requirementRepository.findById(90L)).thenReturn(Optional.of(req));
        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));
        when(orderItemRepository.findById(501L)).thenReturn(Optional.of(order.getOrderItems().get(0)));
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(12);
        MaterialOut mo = new MaterialOut();
        mo.setId(77L);
        when(materialOutService.createMaterialOutWithLockedProduct(
                eq(bms), anyInt(), anyInt(), eq(MaterialOutSourceType.ORDER_SHORTAGE_FULFILL), eq(false),
                anyString(), anyString(), eq("scm@bentork.com"), anyString(), eq(order), any(), isNull()))
                .thenReturn(mo);
        when(requirementRepository.save(any(OrderStockRequirement.class))).thenAnswer(inv -> inv.getArgument(0));

        // Partial fulfillment of 4 -> PARTIAL (still need 6)
        FulfillShortageRequestDTO partial = new FulfillShortageRequestDTO();
        partial.setQuantity(4);
        OrderStockRequirementResponseDTO r1 = allocationService.fulfillShortage(90L, partial, "scm@bentork.com");
        assertEquals("PARTIAL", r1.getStatus());
        assertEquals(4, r1.getDeductedQuantity());
        assertEquals(6, r1.getShortageQuantity());

        // Over-fulfillment rejected (7 > remaining 6)
        FulfillShortageRequestDTO tooMuch = new FulfillShortageRequestDTO();
        tooMuch.setQuantity(7);
        assertThrows(IllegalArgumentException.class,
                () -> allocationService.fulfillShortage(90L, tooMuch, "scm@bentork.com"));

        // Default null DTO fulfills remaining 6 -> FULFILLED
        OrderStockRequirementResponseDTO r2 = allocationService.fulfillShortage(90L, null, "scm@bentork.com");
        assertEquals("FULFILLED", r2.getStatus());
        assertEquals(10, r2.getDeductedQuantity());
        assertEquals(0, r2.getShortageQuantity());
    }
}

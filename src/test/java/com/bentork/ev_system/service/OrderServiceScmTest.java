package com.bentork.ev_system.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.ScmItemDTO;
import com.bentork.ev_system.dto.request.UpdateScmDetailsDTO;
import com.bentork.ev_system.dto.response.OrderResponse;
import com.bentork.ev_system.enums.OrderStatus;
import com.bentork.ev_system.enums.ProductionStatus;
import com.bentork.ev_system.model.BatteryData;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderItem;
import com.bentork.ev_system.repository.BatteryDataRepository;
import com.bentork.ev_system.repository.OrderItemRepository;
import com.bentork.ev_system.repository.OrderPaymentRepository;
import com.bentork.ev_system.repository.OrderRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.UserRepository;
import com.bentork.ev_system.service.interfaces.IUserNotificationService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceScmTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private OrderItemRepository orderItemRepository;
    @Mock
    private OrderPaymentRepository orderPaymentRepository;
    @Mock
    private BatteryDataRepository batteryDataRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private IUserNotificationService userNotificationService;
    @Mock
    private OrderStockAllocationService orderStockAllocationService;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderRepository,
                orderItemRepository,
                orderPaymentRepository,
                batteryDataRepository,
                userRepository,
                productRepository,
                userNotificationService,
                orderStockAllocationService);
    }

    private Order buildProductionCompleteOrder() {
        Order order = new Order();
        order.setId(1L);
        order.setOrderNumber("ORD-20261219-0001");
        order.setAssignedUserId(10L);
        order.setCustomerName("Acme Fleet");
        order.setOrderStatus(OrderStatus.PRODUCTION_COMPLETE.getValue());
        order.setProductionStatus(ProductionStatus.COMPLETED.getValue());

        OrderItem item1 = new OrderItem(order, "48V 30Ah Pack", 2);
        item1.setId(101L);
        OrderItem item2 = new OrderItem(order, "60V 40Ah Pack", 1);
        item2.setId(102L);
        order.setOrderItems(new ArrayList<>(List.of(item1, item2)));
        return order;
    }

    private ScmItemDTO scmItem(Long orderItemId, List<String> barcodes, int serviceMonths, int fullMonths,
                               String startDate, String endDate) {
        ScmItemDTO dto = new ScmItemDTO();
        dto.setOrderItemId(orderItemId);
        dto.setBarcodes(barcodes);
        dto.setServiceWarrantyMonths(serviceMonths);
        dto.setFullWarrantyMonths(fullMonths);
        dto.setWarrantyStartDate(startDate);
        dto.setWarrantyEndDate(endDate);
        return dto;
    }

    @Test
    @DisplayName("updateScmDetails trims barcodes, sets full & sequential service warranty on BatteryData")
    @SuppressWarnings("unchecked")
    void testUpdateScmDetails_SuccessWithServiceWarranty() {
        Order order = buildProductionCompleteOrder();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderItemRepository.findById(101L)).thenReturn(Optional.of(order.getOrderItems().get(0)));
        when(orderItemRepository.findById(102L)).thenReturn(Optional.of(order.getOrderItems().get(1)));
        when(batteryDataRepository.existsByBarcode(anyString())).thenReturn(false);
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateScmDetailsDTO dto = new UpdateScmDetailsDTO();
        dto.setInvoiceNumber(" INV-100 ");
        dto.setTrackingId(" TRK-999 ");
        dto.setItems(List.of(
                scmItem(101L, List.of(" BC-001 ", "BC-002"), 6, 12, "2026-01-01", null),
                scmItem(102L, List.of("BC-003"), 0, 24, "2026-02-01", "2028-02-01")
        ));

        OrderResponse resp = orderService.updateScmDetails(1L, dto, "scm@bentork.com");

        assertEquals(OrderStatus.SCM_COMPLETE.getValue(), resp.getOrderStatus());
        assertEquals("INV-100", resp.getInvoiceNumber());
        assertEquals("TRK-999", resp.getTrackingId());
        assertEquals(List.of("BC-001", "BC-002", "BC-003"), resp.getBarcodes());

        ArgumentCaptor<List<BatteryData>> captor = ArgumentCaptor.forClass(List.class);
        verify(batteryDataRepository).saveAll(captor.capture());
        List<BatteryData> savedBatteries = captor.getValue();
        assertEquals(3, savedBatteries.size());

        BatteryData b1 = savedBatteries.get(0);
        assertEquals("BC-001", b1.getBarcode());
        assertEquals(LocalDate.of(2026, 1, 1), b1.getWarrantyStartDate());
        assertEquals(LocalDate.of(2027, 1, 1), b1.getWarrantyEndDate());
        assertEquals(LocalDate.of(2027, 1, 1), b1.getServiceWarrantyStartDate());
        assertEquals(LocalDate.of(2027, 7, 1), b1.getServiceWarrantyEndDate());

        BatteryData b3 = savedBatteries.get(2);
        assertEquals("BC-003", b3.getBarcode());
        assertEquals(LocalDate.of(2026, 2, 1), b3.getWarrantyStartDate());
        assertEquals(LocalDate.of(2028, 2, 1), b3.getWarrantyEndDate());
        assertNull(b3.getServiceWarrantyStartDate());
        assertNull(b3.getServiceWarrantyEndDate());
    }

    @Test
    @DisplayName("updateScmDetails rejects duplicate orderItemId, missing items, blank/duplicate/existing barcodes, and bad dates")
    void testUpdateScmDetails_Validations() {
        Order order = buildProductionCompleteOrder();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        // Duplicate orderItemId
        UpdateScmDetailsDTO dupItem = new UpdateScmDetailsDTO();
        dupItem.setInvoiceNumber("INV-1");
        dupItem.setTrackingId("TRK-1");
        dupItem.setItems(List.of(
                scmItem(101L, List.of("A1", "A2"), 0, 12, null, null),
                scmItem(101L, List.of("A3", "A4"), 0, 12, null, null)
        ));
        when(orderItemRepository.findById(101L)).thenReturn(Optional.of(order.getOrderItems().get(0)));
        when(batteryDataRepository.existsByBarcode(anyString())).thenReturn(false);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(1L, dupItem, "scm@bentork.com"));

        // Missing item 102
        UpdateScmDetailsDTO missingItem = new UpdateScmDetailsDTO();
        missingItem.setInvoiceNumber("INV-1");
        missingItem.setTrackingId("TRK-1");
        missingItem.setItems(List.of(
                scmItem(101L, List.of("A1", "A2"), 0, 12, null, null)
        ));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(1L, missingItem, "scm@bentork.com"));

        // Duplicate barcode within request
        when(orderItemRepository.findById(102L)).thenReturn(Optional.of(order.getOrderItems().get(1)));
        UpdateScmDetailsDTO dupBarcode = new UpdateScmDetailsDTO();
        dupBarcode.setInvoiceNumber("INV-1");
        dupBarcode.setTrackingId("TRK-1");
        dupBarcode.setItems(List.of(
                scmItem(101L, List.of("DUP-1", "A2"), 0, 12, null, null),
                scmItem(102L, List.of(" DUP-1 "), 0, 12, null, null)
        ));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(1L, dupBarcode, "scm@bentork.com"));

        // Blank barcode
        UpdateScmDetailsDTO blankBarcode = new UpdateScmDetailsDTO();
        blankBarcode.setInvoiceNumber("INV-1");
        blankBarcode.setTrackingId("TRK-1");
        blankBarcode.setItems(List.of(
                scmItem(101L, List.of("   ", "A2"), 0, 12, null, null),
                scmItem(102L, List.of("A3"), 0, 12, null, null)
        ));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(1L, blankBarcode, "scm@bentork.com"));

        // Existing barcode in DB
        when(batteryDataRepository.existsByBarcode("EXIST-1")).thenReturn(true);
        UpdateScmDetailsDTO existingBarcode = new UpdateScmDetailsDTO();
        existingBarcode.setInvoiceNumber("INV-1");
        existingBarcode.setTrackingId("TRK-1");
        existingBarcode.setItems(List.of(
                scmItem(101L, List.of("EXIST-1", "A2"), 0, 12, null, null),
                scmItem(102L, List.of("A3"), 0, 12, null, null)
        ));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(1L, existingBarcode, "scm@bentork.com"));

        // Malformed date throws IllegalArgumentException (not DateTimeParseException)
        UpdateScmDetailsDTO badDate = new UpdateScmDetailsDTO();
        badDate.setInvoiceNumber("INV-1");
        badDate.setTrackingId("TRK-1");
        badDate.setWarrantyStartDate("19-12-2026");
        badDate.setItems(List.of(
                scmItem(101L, List.of("B1", "B2"), 0, 12, null, null),
                scmItem(102L, List.of("B3"), 0, 12, null, null)
        ));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(1L, badDate, "scm@bentork.com"));

        // Inverted warranty date range
        UpdateScmDetailsDTO invertedDate = new UpdateScmDetailsDTO();
        invertedDate.setInvoiceNumber("INV-1");
        invertedDate.setTrackingId("TRK-1");
        invertedDate.setItems(List.of(
                scmItem(101L, List.of("B1", "B2"), 0, 12, "2027-05-01", "2027-04-01"),
                scmItem(102L, List.of("B3"), 0, 12, null, null)
        ));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(1L, invertedDate, "scm@bentork.com"));

        verify(batteryDataRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("updateScmDetails rejects orders with no OrderItems (e.g. legacy empty quotation order)")
    void testUpdateScmDetails_NoOrderItems() {
        Order order = new Order();
        order.setId(2L);
        order.setOrderStatus(OrderStatus.PRODUCTION_COMPLETE.getValue());
        order.setOrderItems(new ArrayList<>());
        when(orderRepository.findById(2L)).thenReturn(Optional.of(order));

        UpdateScmDetailsDTO dto = new UpdateScmDetailsDTO();
        dto.setInvoiceNumber("INV-2");
        dto.setTrackingId("TRK-2");
        dto.setItems(List.of(scmItem(999L, List.of("BC-1"), 0, 12, null, null)));

        assertThrows(IllegalArgumentException.class,
                () -> orderService.updateScmDetails(2L, dto, "scm@bentork.com"));
    }

    @Test
    @DisplayName("markDispatched creates OrderTracking row and survives null/failing user notifications")
    void testMarkDispatchedAndDelivered_NullUserSafe() {
        Order order = buildProductionCompleteOrder();
        order.setAssignedUserId(null);
        order.setTrackingId("TRK-DISP-1");
        order.setOrderStatus(OrderStatus.SCM_COMPLETE.getValue());

        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        OrderResponse dispatched = orderService.markDispatched(1L, "scm@bentork.com");
        assertEquals(OrderStatus.DISPATCHED.getValue(), dispatched.getOrderStatus());
        assertEquals(1, dispatched.getTrackingUpdates().size());
        assertEquals("dispatched", dispatched.getTrackingUpdates().get(0).getStatus());
        assertTrue(dispatched.getTrackingUpdates().get(0).getDescription().contains("TRK-DISP-1"));
        verifyNoInteractions(userNotificationService);

        // Even if assignedUserId is set and notification throws, markDelivered still succeeds
        order.setAssignedUserId(99L);
        doThrow(new RuntimeException("User not found"))
                .when(userNotificationService).createNotification(any(), any(), any(), any());

        OrderResponse delivered = orderService.markDelivered(1L, " Signed by guard ", "scm@bentork.com");
        assertEquals(OrderStatus.DELIVERED.getValue(), delivered.getOrderStatus());
        assertEquals(2, delivered.getTrackingUpdates().size());
        assertEquals("delivered", delivered.getTrackingUpdates().get(1).getStatus());
    }

    @Test
    @DisplayName("getScmOrders includes delivered by default, filters cleanly, and rejects invalid status")
    void testGetScmOrders_FilterAndDelivered() {
        when(orderRepository.findByOrderStatusInOrderByCreatedAtDesc(anyList())).thenReturn(List.of());

        orderService.getScmOrders();
        verify(orderRepository).findByOrderStatusInOrderByCreatedAtDesc(List.of(
                OrderStatus.PRODUCTION_COMPLETE.getValue(),
                OrderStatus.SCM_COMPLETE.getValue(),
                OrderStatus.DISPATCHED.getValue(),
                OrderStatus.DELIVERED.getValue()
        ));

        orderService.getScmOrders("delivered");
        verify(orderRepository).findByOrderStatusInOrderByCreatedAtDesc(List.of("delivered"));

        assertThrows(IllegalArgumentException.class, () -> orderService.getScmOrders("sales_registered"));
    }

    @Test
    @DisplayName("getScmOrderDetail rejects orders not yet production-complete")
    void testGetScmOrderDetail_NotReady() {
        Order inProd = new Order();
        inProd.setId(5L);
        inProd.setProductionStatus(ProductionStatus.IN_PROGRESS.getValue());
        when(orderRepository.findById(5L)).thenReturn(Optional.of(inProd));

        assertThrows(IllegalArgumentException.class, () -> orderService.getScmOrderDetail(5L));
    }
}

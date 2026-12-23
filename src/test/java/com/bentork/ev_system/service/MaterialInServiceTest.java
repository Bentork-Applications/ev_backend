package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.MaterialInItemRequestDTO;
import com.bentork.ev_system.dto.request.MaterialInRequestDTO;
import com.bentork.ev_system.enums.PurchaseOrderStatus;
import com.bentork.ev_system.model.MaterialIn;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.PurchaseOrder;
import com.bentork.ev_system.model.PurchaseOrderItem;
import com.bentork.ev_system.model.StockLedger;
import com.bentork.ev_system.repository.MaterialInRepository;
import com.bentork.ev_system.repository.OrderStockRequirementRepository;
import com.bentork.ev_system.repository.PurchaseOrderItemRepository;
import com.bentork.ev_system.repository.PurchaseOrderRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;
import com.bentork.ev_system.service.interfaces.IAdminNotificationService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MaterialInServiceTest {

    @Mock
    private MaterialInRepository materialInRepository;
    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;
    @Mock
    private PurchaseOrderItemRepository purchaseOrderItemRepository;
    @Mock
    private StockLedgerRepository stockLedgerRepository;
    @Mock
    private OrderStockRequirementRepository orderStockRequirementRepository;
    @Mock
    private IAdminNotificationService adminNotificationService;

    private MaterialInService materialInService;

    @BeforeEach
    void setUp() {
        materialInService = new MaterialInService(
                materialInRepository,
                purchaseOrderRepository,
                purchaseOrderItemRepository,
                stockLedgerRepository,
                orderStockRequirementRepository,
                adminNotificationService);
    }

    @Test
    @DisplayName("Receiving all of item 1 on a 2-item PO keeps PO PARTIALLY_FULFILLED until item 2 is also fulfilled")
    void testMultiItemFulfillmentLifecycle() {
        PurchaseOrder po = new PurchaseOrder();
        po.setId(1L);
        po.setPoNumber("PO-12345678");
        po.setStatus(PurchaseOrderStatus.APPROVED);

        Product p1 = new Product();
        p1.setId(10L);
        Product p2 = new Product();
        p2.setId(20L);

        PurchaseOrderItem item1 = new PurchaseOrderItem();
        item1.setId(101L);
        item1.setPurchaseOrder(po);
        item1.setProduct(p1);
        item1.setQuantity(10);
        item1.setReceivedQuantity(0);

        PurchaseOrderItem item2 = new PurchaseOrderItem();
        item2.setId(102L);
        item2.setPurchaseOrder(po);
        item2.setProduct(p2);
        item2.setQuantity(5);
        item2.setReceivedQuantity(null); // legacy null row safety

        po.setOrderItems(List.of(item1, item2));

        when(purchaseOrderRepository.findByIdWithLock(1L)).thenReturn(Optional.of(po));
        when(purchaseOrderItemRepository.findById(101L)).thenReturn(Optional.of(item1));
        when(purchaseOrderItemRepository.findById(102L)).thenReturn(Optional.of(item2));
        when(materialInRepository.save(any(MaterialIn.class))).thenAnswer(inv -> {
            MaterialIn m = inv.getArgument(0);
            m.setId(50L);
            return m;
        });

        // 1st receipt: receive ALL of item 1 only
        MaterialInItemRequestDTO reqItem1 = new MaterialInItemRequestDTO();
        reqItem1.setPoItemId(101L);
        reqItem1.setReceivedQuantity(10);

        MaterialInRequestDTO req1 = new MaterialInRequestDTO();
        req1.setPurchaseOrderId(1L);
        req1.setItems(List.of(reqItem1));

        materialInService.processMaterialIn(req1, "scm@bentork.com");
        assertEquals(10, item1.getReceivedQuantity());
        assertEquals(PurchaseOrderStatus.PARTIALLY_FULFILLED, po.getStatus());

        // 2nd receipt: receive ALL of item 2 (had null receivedQuantity)
        MaterialInItemRequestDTO reqItem2 = new MaterialInItemRequestDTO();
        reqItem2.setPoItemId(102L);
        reqItem2.setReceivedQuantity(5);

        MaterialInRequestDTO req2 = new MaterialInRequestDTO();
        req2.setPurchaseOrderId(1L);
        req2.setItems(List.of(reqItem2));

        materialInService.processMaterialIn(req2, "scm@bentork.com");
        assertEquals(5, item2.getReceivedQuantity());
        assertEquals(PurchaseOrderStatus.FULFILLED, po.getStatus());

        verify(stockLedgerRepository, times(2)).save(any(StockLedger.class));
    }

    @Test
    @DisplayName("processMaterialIn rejects duplicate poItemId and over-receipt")
    void testValidations() {
        PurchaseOrder po = new PurchaseOrder();
        po.setId(2L);
        po.setStatus(PurchaseOrderStatus.APPROVED);

        PurchaseOrderItem item = new PurchaseOrderItem();
        item.setId(201L);
        item.setPurchaseOrder(po);
        item.setQuantity(5);
        item.setReceivedQuantity(3);
        po.setOrderItems(List.of(item));

        when(purchaseOrderRepository.findByIdWithLock(2L)).thenReturn(Optional.of(po));
        when(purchaseOrderItemRepository.findById(201L)).thenReturn(Optional.of(item));
        when(materialInRepository.save(any(MaterialIn.class))).thenAnswer(inv -> inv.getArgument(0));

        // Duplicate poItemId
        MaterialInItemRequestDTO dup1 = new MaterialInItemRequestDTO();
        dup1.setPoItemId(201L);
        dup1.setReceivedQuantity(1);
        MaterialInItemRequestDTO dup2 = new MaterialInItemRequestDTO();
        dup2.setPoItemId(201L);
        dup2.setReceivedQuantity(1);
        MaterialInRequestDTO dupReq = new MaterialInRequestDTO();
        dupReq.setPurchaseOrderId(2L);
        dupReq.setItems(List.of(dup1, dup2));

        assertThrows(IllegalArgumentException.class,
                () -> materialInService.processMaterialIn(dupReq, "scm@bentork.com"));

        // Over-receipt (3 already received + 3 > 5)
        MaterialInItemRequestDTO over = new MaterialInItemRequestDTO();
        over.setPoItemId(201L);
        over.setReceivedQuantity(3);
        MaterialInRequestDTO overReq = new MaterialInRequestDTO();
        overReq.setPurchaseOrderId(2L);
        overReq.setItems(List.of(over));

        assertThrows(IllegalArgumentException.class,
                () -> materialInService.processMaterialIn(overReq, "scm@bentork.com"));
    }
}

package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.PurchaseOrderItemRequestDTO;
import com.bentork.ev_system.dto.request.PurchaseOrderRequestDTO;
import com.bentork.ev_system.dto.request.VendorRequestDTO;
import com.bentork.ev_system.dto.response.PurchaseOrderResponseDTO;
import com.bentork.ev_system.dto.response.VendorResponseDTO;
import com.bentork.ev_system.enums.PurchaseOrderStatus;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.PurchaseOrder;
import com.bentork.ev_system.model.Vendor;
import com.bentork.ev_system.repository.MaterialInRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.PurchaseOrderRepository;
import com.bentork.ev_system.repository.VendorRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PurchaseOrderAndVendorServiceTest {

    @Mock
    private PurchaseOrderRepository poRepository;
    @Mock
    private VendorRepository vendorRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private MaterialInRepository materialInRepository;

    private VendorService vendorService;
    private PurchaseOrderService poService;

    @BeforeEach
    void setUp() {
        vendorService = new VendorService(vendorRepository);
        poService = new PurchaseOrderService(poRepository, vendorRepository, productRepository, materialInRepository, vendorService);
    }

    @Test
    @DisplayName("createPurchaseOrder rejects inactive vendor, inactive product, and duplicate product IDs")
    void testCreatePurchaseOrder_Guards() {
        Vendor inactiveVendor = new Vendor();
        inactiveVendor.setId(1L);
        inactiveVendor.setName("Old Vendor");
        inactiveVendor.setActive(false);

        Vendor activeVendor = new Vendor();
        activeVendor.setId(2L);
        activeVendor.setName("Good Vendor");
        activeVendor.setActive(true);

        Product inactiveProduct = new Product();
        inactiveProduct.setId(10L);
        inactiveProduct.setName("Old Cell");
        inactiveProduct.setActive(false);

        Product activeProduct = new Product();
        activeProduct.setId(11L);
        activeProduct.setName("New Cell");
        activeProduct.setActive(true);

        PurchaseOrderItemRequestDTO item1 = new PurchaseOrderItemRequestDTO();
        item1.setProductId(10L);
        item1.setQuantity(5);

        PurchaseOrderRequestDTO inactiveVendorReq = new PurchaseOrderRequestDTO();
        inactiveVendorReq.setVendorId(1L);
        inactiveVendorReq.setItems(List.of(item1));
        when(vendorRepository.findById(1L)).thenReturn(Optional.of(inactiveVendor));
        assertThrows(IllegalArgumentException.class,
                () -> poService.createPurchaseOrder(inactiveVendorReq, "scm@bentork.com"));

        when(vendorRepository.findById(2L)).thenReturn(Optional.of(activeVendor));
        when(productRepository.findById(10L)).thenReturn(Optional.of(inactiveProduct));
        PurchaseOrderRequestDTO inactiveProdReq = new PurchaseOrderRequestDTO();
        inactiveProdReq.setVendorId(2L);
        inactiveProdReq.setItems(List.of(item1));
        assertThrows(IllegalArgumentException.class,
                () -> poService.createPurchaseOrder(inactiveProdReq, "scm@bentork.com"));

        PurchaseOrderItemRequestDTO dupA = new PurchaseOrderItemRequestDTO();
        dupA.setProductId(11L);
        dupA.setQuantity(2);
        PurchaseOrderItemRequestDTO dupB = new PurchaseOrderItemRequestDTO();
        dupB.setProductId(11L);
        dupB.setQuantity(3);
        when(productRepository.findById(11L)).thenReturn(Optional.of(activeProduct));
        PurchaseOrderRequestDTO dupReq = new PurchaseOrderRequestDTO();
        dupReq.setVendorId(2L);
        dupReq.setItems(List.of(dupA, dupB));
        assertThrows(IllegalArgumentException.class,
                () -> poService.createPurchaseOrder(dupReq, "scm@bentork.com"));
    }

    @Test
    @DisplayName("cancelPurchaseOrder cancels DRAFT/APPROVED and rejects fulfilled POs")
    void testCancelPurchaseOrder() {
        Vendor v = new Vendor();
        v.setId(2L);
        v.setName("Vendor");

        PurchaseOrder draft = new PurchaseOrder();
        draft.setId(5L);
        draft.setVendor(v);
        draft.setStatus(PurchaseOrderStatus.DRAFT);
        when(poRepository.findByIdWithLock(5L)).thenReturn(Optional.of(draft));
        when(poRepository.save(any(PurchaseOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        PurchaseOrderResponseDTO cancelled = poService.cancelPurchaseOrder(5L, "scm@bentork.com");
        assertEquals(PurchaseOrderStatus.CANCELLED.getValue(), cancelled.getStatus());

        PurchaseOrder partial = new PurchaseOrder();
        partial.setId(6L);
        partial.setStatus(PurchaseOrderStatus.PARTIALLY_FULFILLED);
        when(poRepository.findByIdWithLock(6L)).thenReturn(Optional.of(partial));
        assertThrows(IllegalArgumentException.class,
                () -> poService.cancelPurchaseOrder(6L, "scm@bentork.com"));
    }

    @Test
    @DisplayName("VendorService updates fields and toggles active flag")
    void testVendorUpdateAndToggle() {
        Vendor v = new Vendor();
        v.setId(3L);
        v.setName("Old");
        v.setActive(true);
        when(vendorRepository.findById(3L)).thenReturn(Optional.of(v));
        when(vendorRepository.save(any(Vendor.class))).thenAnswer(inv -> inv.getArgument(0));

        VendorRequestDTO dto = new VendorRequestDTO();
        dto.setName("Updated Vendor");
        dto.setEmail("vendor@example.com");
        VendorResponseDTO updated = vendorService.updateVendor(3L, dto);
        assertEquals("Updated Vendor", updated.getName());
        assertEquals("vendor@example.com", updated.getEmail());

        VendorResponseDTO toggled = vendorService.toggleVendorStatus(3L);
        assertFalse(toggled.isActive());

        // deleteVendor soft-deletes vendor (active = false) and getAllVendors(true) returns all
        v.setActive(true);
        vendorService.deleteVendor(3L);
        assertFalse(v.isActive());

        when(vendorRepository.findAll()).thenReturn(List.of(v));
        assertEquals(1, vendorService.getAllVendors(true).size());
    }

    @Test
    @DisplayName("updatePurchaseOrder updates DRAFT PO and rejects non-DRAFT POs")
    void testUpdatePurchaseOrder() {
        Vendor vendor = new Vendor();
        vendor.setId(2L);
        vendor.setName("Active Vendor");
        vendor.setActive(true);

        Product product = new Product();
        product.setId(11L);
        product.setName("Updated Pack");
        product.setActive(true);

        PurchaseOrder draft = new PurchaseOrder();
        draft.setId(20L);
        draft.setVendor(vendor);
        draft.setStatus(PurchaseOrderStatus.DRAFT);

        PurchaseOrderItemRequestDTO itemReq = new PurchaseOrderItemRequestDTO();
        itemReq.setProductId(11L);
        itemReq.setQuantity(8);

        PurchaseOrderRequestDTO dto = new PurchaseOrderRequestDTO();
        dto.setVendorId(2L);
        dto.setDeliveryLocation("Mumbai Depot");
        dto.setItems(List.of(itemReq));

        when(poRepository.findByIdWithLock(20L)).thenReturn(Optional.of(draft));
        when(vendorRepository.findById(2L)).thenReturn(Optional.of(vendor));
        when(productRepository.findById(11L)).thenReturn(Optional.of(product));
        when(poRepository.save(any(PurchaseOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        PurchaseOrderResponseDTO updated = poService.updatePurchaseOrder(20L, dto, "scm@bentork.com");
        assertEquals("Mumbai Depot", updated.getDeliveryLocation());
        assertEquals(1, updated.getItems().size());
        assertEquals(8, updated.getItems().get(0).getQuantity());

        draft.setStatus(PurchaseOrderStatus.APPROVED);
        assertThrows(IllegalArgumentException.class,
                () -> poService.updatePurchaseOrder(20L, dto, "scm@bentork.com"));
    }

    @Test
    @DisplayName("deletePurchaseOrder deletes DRAFT/CANCELLED with no receipts and blocks APPROVED or receipted POs")
    void testDeletePurchaseOrder() {
        PurchaseOrder draft = new PurchaseOrder();
        draft.setId(30L);
        draft.setStatus(PurchaseOrderStatus.DRAFT);
        when(poRepository.findByIdWithLock(30L)).thenReturn(Optional.of(draft));
        when(materialInRepository.existsByPurchaseOrderId(30L)).thenReturn(false);

        poService.deletePurchaseOrder(30L, "scm@bentork.com");
        verify(poRepository).delete(draft);

        PurchaseOrder cancelledWithReceipt = new PurchaseOrder();
        cancelledWithReceipt.setId(31L);
        cancelledWithReceipt.setStatus(PurchaseOrderStatus.CANCELLED);
        when(poRepository.findByIdWithLock(31L)).thenReturn(Optional.of(cancelledWithReceipt));
        when(materialInRepository.existsByPurchaseOrderId(31L)).thenReturn(true);

        assertThrows(IllegalArgumentException.class,
                () -> poService.deletePurchaseOrder(31L, "scm@bentork.com"));

        PurchaseOrder approved = new PurchaseOrder();
        approved.setId(32L);
        approved.setStatus(PurchaseOrderStatus.APPROVED);
        when(poRepository.findByIdWithLock(32L)).thenReturn(Optional.of(approved));

        assertThrows(IllegalArgumentException.class,
                () -> poService.deletePurchaseOrder(32L, "scm@bentork.com"));
        verify(poRepository, times(1)).delete(any(PurchaseOrder.class));
    }
}

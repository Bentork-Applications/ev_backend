package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.ProductionMaterialConsumeRequestDTO;
import com.bentork.ev_system.dto.response.MaterialOutResponseDTO;
import com.bentork.ev_system.dto.response.ProductionMaterialConsumeResponseDTO;
import com.bentork.ev_system.enums.MaterialOutSourceType;
import com.bentork.ev_system.model.MaterialOut;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.repository.MaterialOutRepository;
import com.bentork.ev_system.repository.OrderRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;
import com.bentork.ev_system.service.interfaces.IAdminNotificationService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionMaterialServiceTest {

    @Mock
    private ProductRepository productRepository;
    @Mock
    private StockLedgerRepository stockLedgerRepository;
    @Mock
    private MaterialOutRepository materialOutRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private InventoryStockService inventoryStockService;
    @Mock
    private MaterialOutService materialOutService;
    @Mock
    private IAdminNotificationService adminNotificationService;

    private ProductionMaterialService service;

    @BeforeEach
    void setUp() {
        service = new ProductionMaterialService(
                productRepository,
                stockLedgerRepository,
                materialOutRepository,
                orderRepository,
                inventoryStockService,
                materialOutService,
                adminNotificationService);
    }

    private Product product(Long id, String name, boolean active) {
        Product p = new Product();
        p.setId(id);
        p.setName(name);
        p.setActive(active);
        return p;
    }

    @Test
    @DisplayName("Consuming 50 Lithium Cells from 200 stock deducts via PRODUCTION_USAGE and reports 150 remaining")
    void testConsumeMaterials_SingleItemSuccess() {
        Product cells = product(15L, "Lithium Cells", true);
        Order order = new Order();
        order.setId(42L);
        order.setOrderNumber("ORD-20261223-0042");

        when(orderRepository.findById(42L)).thenReturn(Optional.of(order));
        when(productRepository.findByIdWithLock(15L)).thenReturn(Optional.of(cells));
        when(inventoryStockService.getAvailableStock(15L)).thenReturn(200);

        MaterialOut mo = new MaterialOut();
        mo.setId(300L);
        mo.setProduct(cells);
        mo.setQuantity(50);
        MaterialOutResponseDTO moResp = new MaterialOutResponseDTO();
        moResp.setId(300L);
        moResp.setQuantity(50);
        moResp.setSourceType("PRODUCTION_USAGE");

        when(materialOutService.createMaterialOutWithLockedProduct(
                eq(cells), eq(50), eq(200), eq(MaterialOutSourceType.PRODUCTION_USAGE), eq(true),
                eq("Pack Assembly"), eq("Production (ORD-20261223-0042)"), eq("prod@bentork.com"),
                any(), eq(order), isNull(), isNull()))
                .thenReturn(mo);
        when(materialOutService.mapToResponse(mo)).thenReturn(moResp);

        ProductionMaterialConsumeRequestDTO.Item item = new ProductionMaterialConsumeRequestDTO.Item();
        item.setProductId(15L);
        item.setQuantity(50);
        ProductionMaterialConsumeRequestDTO req = new ProductionMaterialConsumeRequestDTO();
        req.setOrderId(42L);
        req.setPurpose("Pack Assembly");
        req.setItems(List.of(item));

        ProductionMaterialConsumeResponseDTO resp = service.consumeMaterials(req, "prod@bentork.com");
        assertFalse(resp.isDuplicateRequest());
        assertEquals(42L, resp.getOrderId());
        assertEquals(1, resp.getItems().size());
        assertEquals(150, resp.getItems().get(0).getRemainingStock());
        verify(adminNotificationService, never()).notifyScmAdminsOfProductionShortage(any(), anyInt(), anyInt(), any(), any());
    }

    @Test
    @DisplayName("Multi-item batch aborts atomically when any item lacks stock and alerts SCM admins")
    void testConsumeMaterials_AtomicShortageRejection() {
        Product cells = product(15L, "Lithium Cells", true);
        Product bms = product(7L, "BMS Board", true);

        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(bms));
        when(productRepository.findByIdWithLock(15L)).thenReturn(Optional.of(cells));
        when(inventoryStockService.getAvailableStock(15L)).thenReturn(100);
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(3);

        ProductionMaterialConsumeRequestDTO.Item item1 = new ProductionMaterialConsumeRequestDTO.Item();
        item1.setProductId(15L);
        item1.setQuantity(50);
        ProductionMaterialConsumeRequestDTO.Item item2 = new ProductionMaterialConsumeRequestDTO.Item();
        item2.setProductId(7L);
        item2.setQuantity(10);

        ProductionMaterialConsumeRequestDTO req = new ProductionMaterialConsumeRequestDTO();
        req.setItems(List.of(item1, item2));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.consumeMaterials(req, "prod@bentork.com"));
        assertTrue(ex.getMessage().contains("BMS Board"));
        assertTrue(ex.getMessage().contains("Shortage: 7"));
        verify(materialOutService, never()).createMaterialOutWithLockedProduct(
                any(), anyInt(), anyInt(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), any());
        verify(adminNotificationService).notifyScmAdminsOfProductionShortage(
                eq(bms), eq(10), eq(3), isNull(), eq("prod@bentork.com"));
    }

    @Test
    @DisplayName("Duplicate productId lines in one request aggregate quantities before stock check")
    void testConsumeMaterials_AggregatesDuplicateProductLines() {
        Product cells = product(15L, "Lithium Cells", true);
        when(productRepository.findByIdWithLock(15L)).thenReturn(Optional.of(cells));
        when(inventoryStockService.getAvailableStock(15L)).thenReturn(50);

        ProductionMaterialConsumeRequestDTO.Item i1 = new ProductionMaterialConsumeRequestDTO.Item();
        i1.setProductId(15L);
        i1.setQuantity(30);
        ProductionMaterialConsumeRequestDTO.Item i2 = new ProductionMaterialConsumeRequestDTO.Item();
        i2.setProductId(15L);
        i2.setQuantity(30);

        ProductionMaterialConsumeRequestDTO req = new ProductionMaterialConsumeRequestDTO();
        req.setItems(List.of(i1, i2));

        assertThrows(IllegalArgumentException.class, () -> service.consumeMaterials(req, "prod@bentork.com"));
        verify(materialOutService, never()).createMaterialOutWithLockedProduct(
                any(), anyInt(), anyInt(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), any());
        verify(adminNotificationService).notifyScmAdminsOfProductionShortage(
                eq(cells), eq(60), eq(50), isNull(), eq("prod@bentork.com"));
    }

    @Test
    @DisplayName("Idempotency key returns existing deduction without double-deducting")
    void testConsumeMaterials_Idempotency() {
        Product cells = product(15L, "Lithium Cells", true);
        MaterialOut existing = new MaterialOut();
        existing.setId(501L);
        existing.setProduct(cells);
        existing.setQuantity(50);

        MaterialOutResponseDTO mapped = new MaterialOutResponseDTO();
        mapped.setId(501L);
        mapped.setQuantity(50);

        when(materialOutRepository.findByIdempotencyKeyStartingWithOrderByIdAsc("batch-key-1::"))
                .thenReturn(List.of(existing));
        when(inventoryStockService.getAvailableStock(15L)).thenReturn(150);
        when(materialOutService.mapToResponse(existing)).thenReturn(mapped);

        ProductionMaterialConsumeRequestDTO.Item item = new ProductionMaterialConsumeRequestDTO.Item();
        item.setProductId(15L);
        item.setQuantity(50);
        ProductionMaterialConsumeRequestDTO req = new ProductionMaterialConsumeRequestDTO();
        req.setIdempotencyKey("batch-key-1");
        req.setItems(List.of(item));

        ProductionMaterialConsumeResponseDTO resp = service.consumeMaterials(req, "prod@bentork.com");
        assertTrue(resp.isDuplicateRequest());
        assertEquals(150, resp.getItems().get(0).getRemainingStock());
        verify(materialOutService, never()).createMaterialOutWithLockedProduct(
                any(), anyInt(), anyInt(), any(), anyBoolean(), any(), any(), any(), any(), any(), any(), any());
    }
}

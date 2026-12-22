package com.bentork.ev_system.service;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.MaterialOutRequestDTO;
import com.bentork.ev_system.dto.response.MaterialOutResponseDTO;
import com.bentork.ev_system.model.MaterialOut;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.StockLedger;
import com.bentork.ev_system.repository.MaterialOutRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MaterialOutServiceTest {

    @Mock
    private MaterialOutRepository materialOutRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private StockLedgerRepository stockLedgerRepository;
    @Mock
    private InventoryStockService inventoryStockService;

    private MaterialOutService materialOutService;

    @BeforeEach
    void setUp() {
        materialOutService = new MaterialOutService(
                materialOutRepository,
                productRepository,
                stockLedgerRepository,
                inventoryStockService);
    }

    @Test
    @DisplayName("processMaterialOut locks product row, maps full ProductResponse, and rejects insufficient stock")
    void testProcessMaterialOut() {
        Product p = new Product();
        p.setId(7L);
        p.setName("48V Battery");
        p.setBarcode("PROD-BAR-007");
        p.setModelNumber("M48");
        p.setCategory("Battery");
        p.setBrand("Bentork");
        p.setActive(true);

        when(productRepository.findByIdWithLock(7L)).thenReturn(Optional.of(p));
        when(inventoryStockService.getAvailableStock(7L)).thenReturn(10);
        when(materialOutRepository.save(any(MaterialOut.class))).thenAnswer(inv -> {
            MaterialOut mo = inv.getArgument(0);
            mo.setId(99L);
            return mo;
        });

        MaterialOutRequestDTO okReq = new MaterialOutRequestDTO();
        okReq.setProductId(7L);
        okReq.setQuantity(4);
        okReq.setPurpose("Production");
        okReq.setIssuedTo("Line A");

        MaterialOutResponseDTO resp = materialOutService.processMaterialOut(okReq, "scm@bentork.com");
        assertEquals(99L, resp.getId());
        assertEquals("PROD-BAR-007", resp.getProduct().getBarcode());
        assertEquals("M48", resp.getProduct().getModelNumber());
        verify(productRepository).findByIdWithLock(7L);
        verify(stockLedgerRepository).save(any(StockLedger.class));

        MaterialOutRequestDTO tooMuch = new MaterialOutRequestDTO();
        tooMuch.setProductId(7L);
        tooMuch.setQuantity(11);
        tooMuch.setPurpose("Production");
        tooMuch.setIssuedTo("Line A");

        assertThrows(IllegalArgumentException.class,
                () -> materialOutService.processMaterialOut(tooMuch, "scm@bentork.com"));
        verify(stockLedgerRepository, times(1)).save(any(StockLedger.class));
    }
}

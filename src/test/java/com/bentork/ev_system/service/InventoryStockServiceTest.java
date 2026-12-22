package com.bentork.ev_system.service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.StockAdjustmentRequestDTO;
import com.bentork.ev_system.dto.response.InventoryStockResponseDTO;
import com.bentork.ev_system.dto.response.StockLedgerEntryDTO;
import com.bentork.ev_system.enums.StockTransactionType;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.StockLedger;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryStockServiceTest {

    @Mock
    private StockLedgerRepository stockLedgerRepository;
    @Mock
    private ProductRepository productRepository;

    private InventoryStockService service;

    @BeforeEach
    void setUp() {
        service = new InventoryStockService(stockLedgerRepository, productRepository);
    }

    @Test
    @DisplayName("getAllStocks batches aggregation via single GROUP BY query instead of N+1")
    void testGetAllStocks_Batched() {
        Product p1 = new Product();
        p1.setId(1L);
        p1.setName("Battery A");
        p1.setBarcode("B-1");
        Product p2 = new Product();
        p2.setId(2L);
        p2.setName("Battery B");

        when(productRepository.findAll()).thenReturn(List.of(p1, p2));
        when(stockLedgerRepository.getAllAvailableStocks())
                .thenReturn(Collections.singletonList(new Object[]{1L, 15L}));

        List<InventoryStockResponseDTO> stocks = service.getAllStocks();
        assertEquals(2, stocks.size());
        assertEquals(15, stocks.get(0).getAvailableQuantity());
        assertEquals("B-1", stocks.get(0).getProduct().getBarcode());
        assertEquals(0, stocks.get(1).getAvailableQuantity());

        verify(stockLedgerRepository, times(1)).getAllAvailableStocks();
        verify(stockLedgerRepository, never()).getAvailableStockByProductId(any());
    }

    @Test
    @DisplayName("adjustStock prevents zero delta and negative stock, records ADJUSTMENT ledger entry")
    void testAdjustStock() {
        Product p = new Product();
        p.setId(1L);
        p.setName("Cell Pack");
        when(productRepository.findByIdWithLock(1L)).thenReturn(Optional.of(p));
        when(stockLedgerRepository.getAvailableStockByProductId(1L)).thenReturn(5L);

        StockAdjustmentRequestDTO zero = new StockAdjustmentRequestDTO();
        zero.setProductId(1L);
        zero.setQuantityDelta(0);
        zero.setReference("Audit");
        assertThrows(IllegalArgumentException.class, () -> service.adjustStock(zero, "scm@bentork.com"));

        StockAdjustmentRequestDTO tooNeg = new StockAdjustmentRequestDTO();
        tooNeg.setProductId(1L);
        tooNeg.setQuantityDelta(-6);
        tooNeg.setReference("Damaged");
        assertThrows(IllegalArgumentException.class, () -> service.adjustStock(tooNeg, "scm@bentork.com"));

        StockAdjustmentRequestDTO ok = new StockAdjustmentRequestDTO();
        ok.setProductId(1L);
        ok.setQuantityDelta(-3);
        ok.setReference(" Damaged during audit ");
        InventoryStockResponseDTO resp = service.adjustStock(ok, "scm@bentork.com");
        assertEquals(2, resp.getAvailableQuantity());
        verify(stockLedgerRepository).save(any(StockLedger.class));
    }

    @Test
    @DisplayName("getStockLedger maps entries cleanly and rejects missing product")
    void testGetStockLedger() {
        when(productRepository.existsById(99L)).thenReturn(false);
        assertThrows(IllegalArgumentException.class, () -> service.getStockLedger(99L));

        Product p = new Product();
        p.setId(1L);
        p.setName("Pack");
        StockLedger entry = new StockLedger();
        entry.setId(10L);
        entry.setProduct(p);
        entry.setTransactionType(StockTransactionType.IN);
        entry.setQuantity(12);
        entry.setReferenceId("MIN-ABC");
        entry.setTransactionDate(LocalDateTime.now());
        entry.setCreatedByEmail("scm@bentork.com");

        when(productRepository.existsById(1L)).thenReturn(true);
        when(stockLedgerRepository.findByProductIdOrderByTransactionDateDesc(1L)).thenReturn(List.of(entry));

        List<StockLedgerEntryDTO> ledger = service.getStockLedger(1L);
        assertEquals(1, ledger.size());
        assertEquals("IN", ledger.get(0).getTransactionType());
        assertEquals("MIN-ABC", ledger.get(0).getReferenceId());
    }
}

package com.bentork.ev_system.service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bentork.ev_system.dto.request.StockAdjustmentRequestDTO;
import com.bentork.ev_system.dto.response.InventoryStockResponseDTO;
import com.bentork.ev_system.dto.response.StockLedgerEntryDTO;
import com.bentork.ev_system.enums.StockTransactionType;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.StockLedger;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class InventoryStockService {

    private final StockLedgerRepository stockLedgerRepository;
    private final ProductRepository productRepository;

    public Integer getAvailableStock(Long productId) {
        Long stock = stockLedgerRepository.getAvailableStockByProductId(productId);
        return stock != null ? Math.toIntExact(stock) : 0;
    }

    public List<InventoryStockResponseDTO> getAllStocks() {
        Map<Long, Integer> stockByProductId = new HashMap<>();
        List<Object[]> rows = stockLedgerRepository.getAllAvailableStocks();
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof Number idNum) {
                    long qty = row[1] instanceof Number qtyNum ? qtyNum.longValue() : 0L;
                    stockByProductId.put(idNum.longValue(), Math.toIntExact(qty));
                }
            }
        }

        return productRepository.findAll().stream()
                .map(product -> new InventoryStockResponseDTO(
                        ProductService.toResponse(product),
                        stockByProductId.getOrDefault(product.getId(), 0)))
                .collect(Collectors.toList());
    }

    public InventoryStockResponseDTO getStockOverview(Long productId) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found with id: " + productId));

        Integer availableStock = getAvailableStock(productId);
        return new InventoryStockResponseDTO(ProductService.toResponse(product), availableStock);
    }

    public List<StockLedgerEntryDTO> getStockLedger(Long productId) {
        if (!productRepository.existsById(productId)) {
            throw new IllegalArgumentException("Product not found with id: " + productId);
        }
        return stockLedgerRepository.findByProductIdOrderByTransactionDateDesc(productId).stream()
                .map(this::mapLedgerEntry)
                .collect(Collectors.toList());
    }

    @Transactional
    public InventoryStockResponseDTO adjustStock(StockAdjustmentRequestDTO dto, String adminEmail) {
        if (dto.getQuantityDelta() == null || dto.getQuantityDelta() == 0) {
            throw new IllegalArgumentException("Adjustment quantity delta must be non-zero");
        }
        if (dto.getReference() == null || dto.getReference().trim().isEmpty()) {
            throw new IllegalArgumentException("Reason or reference is required for stock adjustment");
        }

        Product product = productRepository.findByIdWithLock(dto.getProductId())
                .orElseThrow(() -> new IllegalArgumentException("Product not found with id: " + dto.getProductId()));

        int currentStock = getAvailableStock(product.getId());
        int newStock = Math.addExact(currentStock, dto.getQuantityDelta());
        if (newStock < 0) {
            throw new IllegalArgumentException(
                    "Adjustment would result in negative stock. Current: " + currentStock
                            + ", Delta: " + dto.getQuantityDelta());
        }

        StockLedger entry = new StockLedger();
        entry.setProduct(product);
        entry.setTransactionType(StockTransactionType.ADJUSTMENT);
        entry.setQuantity(dto.getQuantityDelta());
        entry.setReferenceId(dto.getReference().trim());
        entry.setTransactionDate(LocalDateTime.now());
        entry.setCreatedByEmail(adminEmail);
        stockLedgerRepository.save(entry);

        return new InventoryStockResponseDTO(ProductService.toResponse(product), newStock);
    }

    private StockLedgerEntryDTO mapLedgerEntry(StockLedger entry) {
        return StockLedgerEntryDTO.builder()
                .id(entry.getId())
                .productId(entry.getProduct() != null ? entry.getProduct().getId() : null)
                .productName(entry.getProduct() != null ? entry.getProduct().getName() : null)
                .transactionType(entry.getTransactionType() != null ? entry.getTransactionType().name() : null)
                .quantity(entry.getQuantity())
                .referenceId(entry.getReferenceId())
                .transactionDate(entry.getTransactionDate())
                .createdByEmail(entry.getCreatedByEmail())
                .createdAt(entry.getCreatedAt())
                .build();
    }
}

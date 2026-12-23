package com.bentork.ev_system.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bentork.ev_system.dto.request.ProductionMaterialConsumeRequestDTO;
import com.bentork.ev_system.dto.response.MaterialOutResponseDTO;
import com.bentork.ev_system.dto.response.ProductionMaterialConsumeResponseDTO;
import com.bentork.ev_system.dto.response.ProductionMaterialStockDTO;
import com.bentork.ev_system.enums.MaterialOutSourceType;
import com.bentork.ev_system.model.MaterialOut;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.repository.MaterialOutRepository;
import com.bentork.ev_system.repository.OrderRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;
import com.bentork.ev_system.service.interfaces.IAdminNotificationService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class ProductionMaterialService {

    private final ProductRepository productRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final MaterialOutRepository materialOutRepository;
    private final OrderRepository orderRepository;
    private final InventoryStockService inventoryStockService;
    private final MaterialOutService materialOutService;
    private final IAdminNotificationService adminNotificationService;

    public List<ProductionMaterialStockDTO> getAvailableMaterials(String category, String itemType, String search) {
        Map<Long, Integer> stockMap = loadAllAvailableStocksMap();
        String normCategory = normalizeFilter(category);
        String normItemType = normalizeFilter(itemType);
        String normSearch = normalizeFilter(search);

        return productRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(p -> normCategory == null
                        || (p.getCategory() != null && p.getCategory().equalsIgnoreCase(normCategory)))
                .filter(p -> normItemType == null
                        || (p.getItemType() != null && p.getItemType().equalsIgnoreCase(normItemType)))
                .filter(p -> matchesSearch(p, normSearch))
                .map(p -> ProductionMaterialStockDTO.builder()
                        .product(ProductService.toResponse(p))
                        .availableQuantity(stockMap.getOrDefault(p.getId(), 0))
                        .build())
                .collect(Collectors.toList());
    }

    /**
     * Atomically deducts one or more materials consumed by Production Admin.
     * Supports optional order linkage and idempotency keys.
     * Never allows negative stock; rejects the whole batch and alerts SCM on shortfall.
     */
    @Transactional
    public ProductionMaterialConsumeResponseDTO consumeMaterials(
            ProductionMaterialConsumeRequestDTO dto,
            String productionAdminEmail) {
        if (dto == null || dto.getItems() == null || dto.getItems().isEmpty()) {
            throw new IllegalArgumentException("At least one material item is required");
        }

        String baseKey = normalizeFilter(dto.getIdempotencyKey());
        if (baseKey != null) {
            if (baseKey.contains("::")) {
                throw new IllegalArgumentException("idempotencyKey must not contain '::'");
            }
            List<MaterialOut> existing = materialOutRepository.findByIdempotencyKeyStartingWithOrderByIdAsc(baseKey + "::");
            if (!existing.isEmpty()) {
                Order linkedOrder = dto.getOrderId() != null
                        ? orderRepository.findById(dto.getOrderId()).orElse(null)
                        : null;
                List<ProductionMaterialConsumeResponseDTO.ConsumedItemResult> results = existing.stream()
                        .map(mo -> {
                            int currentStock = inventoryStockService.getAvailableStock(mo.getProduct().getId());
                            return ProductionMaterialConsumeResponseDTO.ConsumedItemResult.builder()
                                    .materialOut(materialOutService.mapToResponse(mo))
                                    .remainingStock(currentStock)
                                    .message("Already deducted " + mo.getQuantity() + " " + mo.getProduct().getName()
                                            + " (duplicate request ignored). Current stock: " + currentStock + ".")
                                    .build();
                        })
                        .collect(Collectors.toList());
                return ProductionMaterialConsumeResponseDTO.builder()
                        .orderId(linkedOrder != null ? linkedOrder.getId() : dto.getOrderId())
                        .orderNumber(linkedOrder != null ? linkedOrder.getOrderNumber() : null)
                        .duplicateRequest(true)
                        .items(results)
                        .build();
            }
        }

        Order linkedOrder = null;
        if (dto.getOrderId() != null) {
            linkedOrder = orderRepository.findById(dto.getOrderId())
                    .orElseThrow(() -> new IllegalArgumentException("Order not found with ID: " + dto.getOrderId()));
        }

        // Validate and aggregate requested quantities per productId so duplicate lines in one
        // request cannot bypass the stock check.
        Map<Long, Integer> totalRequestedByProductId = new LinkedHashMap<>();
        for (ProductionMaterialConsumeRequestDTO.Item item : dto.getItems()) {
            if (item.getProductId() == null) {
                throw new IllegalArgumentException("Product ID is required for every item");
            }
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new IllegalArgumentException("Quantity must be greater than zero");
            }
            totalRequestedByProductId.merge(item.getProductId(), item.getQuantity(), Math::addExact);
        }

        // Lock distinct products in ascending ID order to prevent AB-BA deadlocks.
        List<Long> sortedProductIds = totalRequestedByProductId.keySet().stream()
                .sorted()
                .collect(Collectors.toList());

        Map<Long, Product> lockedProducts = new HashMap<>();
        Map<Long, Integer> remainingStockByProductId = new HashMap<>();
        for (Long productId : sortedProductIds) {
            Product locked = productRepository.findByIdWithLock(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Product not found with id: " + productId));
            if (!locked.isActive()) {
                throw new IllegalArgumentException("Cannot consume inactive material: " + locked.getName());
            }
            lockedProducts.put(productId, locked);
            remainingStockByProductId.put(productId, inventoryStockService.getAvailableStock(productId));
        }

        // Validate stock for ALL items before performing ANY deduction (atomic all-or-nothing batch).
        for (Map.Entry<Long, Integer> entry : totalRequestedByProductId.entrySet()) {
            Long productId = entry.getKey();
            int requested = entry.getValue();
            int available = remainingStockByProductId.getOrDefault(productId, 0);
            if (requested > available) {
                Product product = lockedProducts.get(productId);
                int shortage = requested - available;
                String orderNum = linkedOrder != null ? linkedOrder.getOrderNumber() : null;
                try {
                    adminNotificationService.notifyScmAdminsOfProductionShortage(
                            product, requested, available, orderNum, productionAdminEmail);
                } catch (Exception e) {
                    log.warn("Failed to notify SCM admins of production shortage for product {}: {}",
                            productId, e.getMessage());
                }
                throw new IllegalArgumentException(
                        "Insufficient stock for '" + product.getName()
                                + "'. Available: " + available
                                + ", Requested: " + requested
                                + ", Shortage: " + shortage);
            }
        }

        String purpose = (dto.getPurpose() != null && !dto.getPurpose().trim().isEmpty())
                ? dto.getPurpose().trim()
                : "Production Consumption";
        String issuedTo = linkedOrder != null
                ? "Production (" + linkedOrder.getOrderNumber() + ")"
                : "Production";

        List<ProductionMaterialConsumeResponseDTO.ConsumedItemResult> results = new ArrayList<>();
        int idx = 0;
        for (ProductionMaterialConsumeRequestDTO.Item item : dto.getItems()) {
            Product lockedProduct = lockedProducts.get(item.getProductId());
            int currentAvailable = remainingStockByProductId.get(item.getProductId());
            String itemNotes = mergeNotes(dto.getNotes(), item.getNotes());
            String itemIdempotencyKey = baseKey != null ? baseKey + "::" + idx : null;

            MaterialOut savedOut = materialOutService.createMaterialOutWithLockedProduct(
                    lockedProduct,
                    item.getQuantity(),
                    currentAvailable,
                    MaterialOutSourceType.PRODUCTION_USAGE,
                    true,
                    purpose,
                    issuedTo,
                    productionAdminEmail,
                    itemNotes,
                    linkedOrder,
                    null,
                    itemIdempotencyKey);

            int remainingAfter = currentAvailable - item.getQuantity();
            remainingStockByProductId.put(item.getProductId(), remainingAfter);

            results.add(ProductionMaterialConsumeResponseDTO.ConsumedItemResult.builder()
                    .materialOut(materialOutService.mapToResponse(savedOut))
                    .remainingStock(remainingAfter)
                    .message("Deducted " + item.getQuantity() + " " + lockedProduct.getName()
                            + " for production. Remaining stock: " + remainingAfter + ".")
                    .build());
            idx++;
        }

        log.info("Production Admin {} consumed {} item line(s){}",
                productionAdminEmail,
                results.size(),
                linkedOrder != null ? " for Order " + linkedOrder.getOrderNumber() : "");

        return ProductionMaterialConsumeResponseDTO.builder()
                .orderId(linkedOrder != null ? linkedOrder.getId() : null)
                .orderNumber(linkedOrder != null ? linkedOrder.getOrderNumber() : null)
                .duplicateRequest(false)
                .items(results)
                .build();
    }

    public List<MaterialOutResponseDTO> getUsageHistory(
            Long orderId,
            Long productId,
            LocalDate fromDate,
            LocalDate toDate) {
        return materialOutService.getFilteredMaterialOuts(
                MaterialOutSourceType.PRODUCTION_USAGE.getValue(),
                orderId,
                productId,
                null,
                fromDate,
                toDate);
    }

    private boolean matchesSearch(Product p, String normSearch) {
        if (normSearch == null) {
            return true;
        }
        String lower = normSearch.toLowerCase();
        return (p.getName() != null && p.getName().toLowerCase().contains(lower))
                || (p.getBarcode() != null && p.getBarcode().toLowerCase().contains(lower))
                || (p.getModelNumber() != null && p.getModelNumber().toLowerCase().contains(lower))
                || (p.getCategory() != null && p.getCategory().toLowerCase().contains(lower));
    }

    private String normalizeFilter(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String mergeNotes(String batchNotes, String itemNotes) {
        String b = normalizeFilter(batchNotes);
        String i = normalizeFilter(itemNotes);
        if (b != null && i != null) {
            return b + " | " + i;
        }
        return i != null ? i : b;
    }

    private Map<Long, Integer> loadAllAvailableStocksMap() {
        Map<Long, Integer> stockMap = new HashMap<>();
        List<Object[]> rows = stockLedgerRepository.getAllAvailableStocks();
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] instanceof Number idNum) {
                    long qty = row[1] instanceof Number qtyNum ? qtyNum.longValue() : 0L;
                    stockMap.put(idNum.longValue(), Math.toIntExact(qty));
                }
            }
        }
        return stockMap;
    }
}

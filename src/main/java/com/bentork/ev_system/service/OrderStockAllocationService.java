package com.bentork.ev_system.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderStockAllocationService {

    private static final List<StockAllocationStatus> OPEN_SHORTAGE_STATUSES =
            List.of(StockAllocationStatus.SHORTAGE, StockAllocationStatus.PARTIAL);

    private final OrderStockRequirementRepository requirementRepository;
    private final OrderItemRepository orderItemRepository;
    private final ProductRepository productRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final InventoryStockService inventoryStockService;
    private final MaterialOutService materialOutService;
    private final IAdminNotificationService adminNotificationService;

    /**
     * Automatically checks inventory and deducts stock for all linked items on a newly placed
     * or updated order. Unlinked items (product == null) are tracked as UNLINKED without failing.
     * Out-of-stock items are recorded as SHORTAGE and trigger SCM notifications.
     */
    @Transactional
    public List<OrderStockRequirement> allocateForOrder(Order order, String triggeredByEmail) {
        if (order == null || order.getOrderItems() == null || order.getOrderItems().isEmpty()) {
            return Collections.emptyList();
        }

        // Lock distinct product IDs in ascending order to prevent AB-BA deadlocks.
        List<Long> sortedProductIds = order.getOrderItems().stream()
                .map(OrderItem::getProduct)
                .filter(p -> p != null && p.getId() != null)
                .map(Product::getId)
                .distinct()
                .sorted()
                .collect(Collectors.toList());

        Map<Long, Product> lockedProducts = new HashMap<>();
        Map<Long, Integer> remainingStockByProductId = new HashMap<>();
        for (Long productId : sortedProductIds) {
            Product locked = productRepository.findByIdWithLock(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Product not found with id: " + productId));
            lockedProducts.put(productId, locked);
            remainingStockByProductId.put(productId, inventoryStockService.getAvailableStock(productId));
        }

        List<OrderStockRequirement> savedRequirements = new ArrayList<>();
        List<OrderStockRequirement> shortages = new ArrayList<>();

        for (OrderItem item : order.getOrderItems()) {
            if (item.getId() == null) {
                log.warn("Skipping stock allocation for unsaved OrderItem '{}' on order {}",
                        item.getProductDetails(), order.getOrderNumber());
                continue;
            }

            Optional<OrderStockRequirement> existingOpt = requirementRepository.findByOrderItemId(item.getId());
            if (existingOpt.isPresent()) {
                OrderStockRequirement existing = existingOpt.get();
                if (existing.getStatus() == StockAllocationStatus.DEDUCTED
                        || existing.getStatus() == StockAllocationStatus.FULFILLED) {
                    savedRequirements.add(existing);
                    continue;
                }
            }

            OrderStockRequirement req = existingOpt.orElseGet(OrderStockRequirement::new);
            req.setOrder(order);
            req.setOrderNumber(order.getOrderNumber());
            req.setOrderItemId(item.getId());
            req.setProductDetails(trimTo500(item.getProductDetails()));
            req.setRequiredQuantity(item.getQuantity());

            Product itemProduct = item.getProduct();
            if (itemProduct == null || itemProduct.getId() == null) {
                req.setProduct(null);
                req.setAvailableAtCheck(0);
                req.setDeductedQuantity(0);
                req.setShortageQuantity(0);
                req.setStatus(StockAllocationStatus.UNLINKED);
                req.setNotes("Order item is not linked to a catalog product; automatic stock deduction skipped.");
                savedRequirements.add(requirementRepository.save(req));
                continue;
            }

            Product lockedProduct = lockedProducts.get(itemProduct.getId());
            int available = remainingStockByProductId.getOrDefault(lockedProduct.getId(), 0);
            int required = item.getQuantity();
            String displayName = lockedProduct.getName() != null ? lockedProduct.getName() : item.getProductDetails();

            req.setProduct(lockedProduct);
            req.setAvailableAtCheck(available);

            if (available >= required) {
                String notes = "Auto-deducted for order " + order.getOrderNumber()
                        + " (Available before: " + available + ", Remaining after: " + (available - required) + ")";
                MaterialOut materialOut = materialOutService.createMaterialOutWithLockedProduct(
                        lockedProduct,
                        required,
                        available,
                        MaterialOutSourceType.ORDER_AUTO,
                        true,
                        "Auto-deducted for Order " + order.getOrderNumber(),
                        order.getCustomerName(),
                        triggeredByEmail,
                        notes,
                        order,
                        item,
                        "ORDER_AUTO:" + item.getId());

                int newRemaining = available - required;
                remainingStockByProductId.put(lockedProduct.getId(), newRemaining);

                req.setDeductedQuantity(required);
                req.setShortageQuantity(0);
                req.setStatus(StockAllocationStatus.DEDUCTED);
                req.setLastMaterialOutId(materialOut.getId());
                req.setNotes("Auto-deducted " + required + " " + displayName
                        + " for order " + order.getOrderNumber() + ". Remaining stock: " + newRemaining + ".");

                savedRequirements.add(requirementRepository.save(req));
            } else {
                // All-or-nothing per line item: keep existing stock untouched and record the full
                // remaining requirement so fulfilling later deducts the exact ordered quantity.
                int deficit = required - available;
                req.setDeductedQuantity(0);
                req.setShortageQuantity(required);
                req.setStatus(StockAllocationStatus.SHORTAGE);
                if (available > 0) {
                    req.setNotes("Need " + required + " " + displayName
                            + " for upcoming order " + order.getOrderNumber()
                            + " (Available: " + available + ", Deficit: " + deficit + ").");
                } else {
                    req.setNotes("Need " + required + " " + displayName
                            + " for upcoming order " + order.getOrderNumber() + ".");
                }
                OrderStockRequirement savedShortage = requirementRepository.save(req);
                savedRequirements.add(savedShortage);
                shortages.add(savedShortage);
            }
        }

        if (!shortages.isEmpty()) {
            try {
                adminNotificationService.notifyScmAdminsOfStockShortage(order, shortages);
            } catch (Exception e) {
                log.warn("Failed to send stock shortage alert for order {}: {}",
                        order.getOrderNumber(), e.getMessage());
            }
        }

        return savedRequirements;
    }

    /**
     * Reverses all active stock deductions for an order (on edit or cancellation) without deleting
     * immutable material_out or stock_ledger rows. Compensating entries use ADJUSTMENT (+qty).
     */
    @Transactional
    public void reverseAllocationsForOrder(Order order, String adminEmail, String reason) {
        if (order == null || order.getId() == null) {
            return;
        }
        List<OrderStockRequirement> requirements = requirementRepository.findByOrderIdOrderByIdAsc(order.getId());
        if (requirements == null || requirements.isEmpty()) {
            return;
        }

        List<Long> sortedProductIdsToLock = requirements.stream()
                .filter(r -> r.getStatus() != StockAllocationStatus.REVERSED
                        && r.getDeductedQuantity() != null && r.getDeductedQuantity() > 0
                        && r.getProduct() != null && r.getProduct().getId() != null)
                .map(r -> r.getProduct().getId())
                .distinct()
                .sorted()
                .collect(Collectors.toList());

        Map<Long, Product> lockedProducts = new HashMap<>();
        for (Long productId : sortedProductIdsToLock) {
            productRepository.findByIdWithLock(productId)
                    .ifPresent(p -> lockedProducts.put(productId, p));
        }

        LocalDateTime now = LocalDateTime.now();
        String safeReason = (reason != null && !reason.isBlank()) ? reason.trim() : "Order allocation reversed";
        String safeAdmin = (adminEmail != null && !adminEmail.isBlank()) ? adminEmail.trim() : "system";

        for (OrderStockRequirement req : requirements) {
            if (req.getStatus() == StockAllocationStatus.REVERSED) {
                continue;
            }
            int deducted = req.getDeductedQuantity() != null ? req.getDeductedQuantity() : 0;
            if (deducted > 0 && req.getProduct() != null && lockedProducts.containsKey(req.getProduct().getId())) {
                Product lockedProduct = lockedProducts.get(req.getProduct().getId());
                StockLedger reversal = new StockLedger();
                reversal.setProduct(lockedProduct);
                reversal.setTransactionType(StockTransactionType.ADJUSTMENT);
                reversal.setQuantity(deducted);
                reversal.setReferenceId("REV-" + order.getOrderNumber() + "-ITEM-" + req.getOrderItemId());
                reversal.setTransactionDate(now);
                reversal.setCreatedByEmail(safeAdmin);
                stockLedgerRepository.save(reversal);
            }

            req.setDeductedQuantity(0);
            req.setShortageQuantity(0);
            req.setStatus(StockAllocationStatus.REVERSED);
            req.setResolvedAt(now);
            req.setResolvedByEmail(safeAdmin);
            req.setNotes(deducted > 0
                    ? "Reversed " + deducted + " deducted unit(s): " + safeReason
                    : "Requirement cancelled: " + safeReason);
            requirementRepository.save(req);
        }
    }

    /**
     * Manually fulfills an open SHORTAGE or PARTIAL requirement once stock has been replenished.
     */
    @Transactional
    public OrderStockRequirementResponseDTO fulfillShortage(
            Long requirementId,
            FulfillShortageRequestDTO dto,
            String scmAdminEmail) {
        OrderStockRequirement req = requirementRepository.findById(requirementId)
                .orElseThrow(() -> new IllegalArgumentException("Stock requirement not found with id: " + requirementId));

        if (req.getStatus() != StockAllocationStatus.SHORTAGE && req.getStatus() != StockAllocationStatus.PARTIAL) {
            throw new IllegalArgumentException(
                    "Only SHORTAGE or PARTIAL requirements can be fulfilled. Current status: " + req.getStatus());
        }
        if (req.getProduct() == null || req.getProduct().getId() == null) {
            throw new IllegalArgumentException("Cannot fulfill shortage for unlinked order item");
        }

        int remainingShortage = req.getShortageQuantity() != null ? req.getShortageQuantity() : 0;
        if (remainingShortage <= 0) {
            throw new IllegalArgumentException("No remaining shortage to fulfill for requirement id: " + requirementId);
        }

        int qtyToFulfill = (dto != null && dto.getQuantity() != null) ? dto.getQuantity() : remainingShortage;
        if (qtyToFulfill <= 0) {
            throw new IllegalArgumentException("Fulfillment quantity must be greater than zero");
        }
        if (qtyToFulfill > remainingShortage) {
            throw new IllegalArgumentException(
                    "Fulfillment quantity (" + qtyToFulfill + ") exceeds remaining shortage (" + remainingShortage + ")");
        }

        Product lockedProduct = productRepository.findByIdWithLock(req.getProduct().getId())
                .orElseThrow(() -> new IllegalArgumentException("Product not found with id: " + req.getProduct().getId()));

        int availableStock = inventoryStockService.getAvailableStock(lockedProduct.getId());
        if (qtyToFulfill > availableStock) {
            throw new IllegalArgumentException(
                    "Insufficient stock to fulfill '" + lockedProduct.getName()
                            + "'. Available: " + availableStock + ", Requested: " + qtyToFulfill);
        }

        Order order = req.getOrder();
        OrderItem orderItem = orderItemRepository.findById(req.getOrderItemId()).orElse(null);
        String customNotes = (dto != null && dto.getNotes() != null && !dto.getNotes().isBlank())
                ? dto.getNotes().trim()
                : "Shortage fulfilled for order " + req.getOrderNumber();

        MaterialOut materialOut = materialOutService.createMaterialOutWithLockedProduct(
                lockedProduct,
                qtyToFulfill,
                availableStock,
                MaterialOutSourceType.ORDER_SHORTAGE_FULFILL,
                false,
                "Shortage fulfilled for Order " + req.getOrderNumber(),
                order != null ? order.getCustomerName() : "Customer",
                scmAdminEmail,
                customNotes,
                order,
                orderItem,
                null);

        int newDeducted = (req.getDeductedQuantity() != null ? req.getDeductedQuantity() : 0) + qtyToFulfill;
        int newShortage = remainingShortage - qtyToFulfill;
        int remainingStockAfter = availableStock - qtyToFulfill;
        String displayName = lockedProduct.getName() != null ? lockedProduct.getName() : req.getProductDetails();

        req.setDeductedQuantity(newDeducted);
        req.setShortageQuantity(newShortage);
        req.setLastMaterialOutId(materialOut.getId());
        if (newShortage == 0) {
            req.setStatus(StockAllocationStatus.FULFILLED);
            req.setResolvedAt(LocalDateTime.now());
            req.setResolvedByEmail(scmAdminEmail);
            req.setNotes("Fulfilled " + qtyToFulfill + " " + displayName
                    + " for order " + req.getOrderNumber() + ". Remaining stock: " + remainingStockAfter + ".");
        } else {
            req.setStatus(StockAllocationStatus.PARTIAL);
            req.setNotes("Partially fulfilled " + qtyToFulfill + " " + displayName
                    + " for order " + req.getOrderNumber() + ". Still need " + newShortage + ".");
        }

        OrderStockRequirement saved = requirementRepository.save(req);
        return mapToDTO(saved, remainingStockAfter);
    }

    public List<OrderStockRequirementResponseDTO> getRequirements(String statusFilter, Long productId, Long orderId) {
        StockAllocationStatus parsedStatus = null;
        if (statusFilter != null && !statusFilter.trim().isEmpty()) {
            parsedStatus = StockAllocationStatus.fromString(statusFilter);
            if (parsedStatus == null) {
                throw new IllegalArgumentException(
                        "Invalid status filter: " + statusFilter
                                + ". Allowed values: DEDUCTED, PARTIAL, SHORTAGE, FULFILLED, REVERSED, UNLINKED");
            }
        }

        Map<Long, Integer> stockMap = loadAllAvailableStocksMap();
        return requirementRepository.findFiltered(parsedStatus, productId, orderId).stream()
                .map(r -> mapToDTO(r, r.getProduct() != null ? stockMap.getOrDefault(r.getProduct().getId(), 0) : null))
                .collect(Collectors.toList());
    }

    public List<OrderStockRequirementResponseDTO> getOrderAllocations(Long orderId) {
        Map<Long, Integer> stockMap = loadAllAvailableStocksMap();
        return requirementRepository.findByOrderIdOrderByIdAsc(orderId).stream()
                .map(r -> mapToDTO(r, r.getProduct() != null ? stockMap.getOrDefault(r.getProduct().getId(), 0) : null))
                .collect(Collectors.toList());
    }

    public Map<Long, List<OrderStockRequirementResponseDTO>> getAllocationsByOrderIds(List<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Integer> stockMap = loadAllAvailableStocksMap();
        return requirementRepository.findByOrderIdIn(orderIds).stream()
                .collect(Collectors.groupingBy(
                        r -> r.getOrder().getId(),
                        Collectors.mapping(
                                r -> mapToDTO(r, r.getProduct() != null ? stockMap.getOrDefault(r.getProduct().getId(), 0) : null),
                                Collectors.toList())));
    }

    public List<ProductShortageSummaryDTO> getShortageSummaryByProduct() {
        List<OrderStockRequirement> openShortages =
                requirementRepository.findByStatusInOrderByCreatedAtAsc(OPEN_SHORTAGE_STATUSES);
        if (openShortages.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, Integer> stockMap = loadAllAvailableStocksMap();
        Map<Long, List<OrderStockRequirement>> grouped = openShortages.stream()
                .filter(r -> r.getProduct() != null && r.getProduct().getId() != null)
                .collect(Collectors.groupingBy(
                        r -> r.getProduct().getId(),
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<ProductShortageSummaryDTO> summaries = new ArrayList<>();
        for (Map.Entry<Long, List<OrderStockRequirement>> entry : grouped.entrySet()) {
            Long productId = entry.getKey();
            List<OrderStockRequirement> items = entry.getValue();
            Product product = items.get(0).getProduct();
            int currentStock = stockMap.getOrDefault(productId, 0);
            int totalShortage = items.stream()
                    .mapToInt(r -> r.getShortageQuantity() != null ? r.getShortageQuantity() : 0)
                    .sum();
            Set<String> orderNumbers = items.stream()
                    .map(OrderStockRequirement::getOrderNumber)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            int recommendedPoQty = Math.max(0, totalShortage - currentStock);

            String message = String.format("Need %d %s for %d upcoming order(s)",
                    totalShortage, product.getName(), orderNumbers.size());
            if (currentStock > 0 && recommendedPoQty > 0) {
                message += String.format(" (In stock: %d, Purchase deficit: %d)", currentStock, recommendedPoQty);
            } else if (recommendedPoQty == 0 && totalShortage > 0) {
                message += " (Stock available — ready to fulfill)";
            }

            summaries.add(ProductShortageSummaryDTO.builder()
                    .productId(productId)
                    .productName(product.getName())
                    .barcode(product.getBarcode())
                    .category(product.getCategory())
                    .unit(product.getUnit())
                    .currentAvailableStock(currentStock)
                    .totalShortageQuantity(totalShortage)
                    .recommendedPurchaseQuantity(recommendedPoQty)
                    .affectedOrderCount(orderNumbers.size())
                    .orderNumbers(new ArrayList<>(orderNumbers))
                    .message(message)
                    .build());
        }
        return summaries;
    }

    public String computeOverallStockStatus(List<OrderStockRequirementResponseDTO> allocations) {
        if (allocations == null || allocations.isEmpty()) {
            return null;
        }
        List<OrderStockRequirementResponseDTO> active = allocations.stream()
                .filter(a -> !StockAllocationStatus.REVERSED.getValue().equalsIgnoreCase(a.getStatus()))
                .collect(Collectors.toList());
        if (active.isEmpty()) {
            return StockAllocationStatus.REVERSED.getValue();
        }
        boolean anyShortage = active.stream()
                .anyMatch(a -> StockAllocationStatus.SHORTAGE.getValue().equalsIgnoreCase(a.getStatus()));
        boolean anyPartial = active.stream()
                .anyMatch(a -> StockAllocationStatus.PARTIAL.getValue().equalsIgnoreCase(a.getStatus()));
        boolean allUnlinked = active.stream()
                .allMatch(a -> StockAllocationStatus.UNLINKED.getValue().equalsIgnoreCase(a.getStatus()));
        boolean allFulfilledOrDeducted = active.stream()
                .allMatch(a -> StockAllocationStatus.DEDUCTED.getValue().equalsIgnoreCase(a.getStatus())
                        || StockAllocationStatus.FULFILLED.getValue().equalsIgnoreCase(a.getStatus()));
        boolean anyFulfilled = active.stream()
                .anyMatch(a -> StockAllocationStatus.FULFILLED.getValue().equalsIgnoreCase(a.getStatus()));

        if (anyShortage) {
            return StockAllocationStatus.SHORTAGE.getValue();
        }
        if (anyPartial) {
            return StockAllocationStatus.PARTIAL.getValue();
        }
        if (allUnlinked) {
            return StockAllocationStatus.UNLINKED.getValue();
        }
        if (allFulfilledOrDeducted) {
            return anyFulfilled ? StockAllocationStatus.FULFILLED.getValue() : StockAllocationStatus.DEDUCTED.getValue();
        }
        return StockAllocationStatus.PARTIAL.getValue();
    }

    public OrderStockRequirementResponseDTO mapToDTO(OrderStockRequirement r, Integer currentAvailableStock) {
        String displayName = r.getProduct() != null && r.getProduct().getName() != null
                ? r.getProduct().getName()
                : r.getProductDetails();
        int required = r.getRequiredQuantity() != null ? r.getRequiredQuantity() : 0;
        int availableAtCheck = r.getAvailableAtCheck() != null ? r.getAvailableAtCheck() : 0;
        int deducted = r.getDeductedQuantity() != null ? r.getDeductedQuantity() : 0;
        int shortage = r.getShortageQuantity() != null ? r.getShortageQuantity() : 0;
        int netDeficitAtCheck = Math.max(0, required - availableAtCheck);

        return OrderStockRequirementResponseDTO.builder()
                .id(r.getId())
                .orderId(r.getOrder() != null ? r.getOrder().getId() : null)
                .orderNumber(r.getOrderNumber())
                .orderItemId(r.getOrderItemId())
                .product(r.getProduct() != null ? ProductService.toResponse(r.getProduct()) : null)
                .productDetails(r.getProductDetails())
                .requiredQuantity(required)
                .availableAtCheck(availableAtCheck)
                .currentAvailableStock(currentAvailableStock)
                .deductedQuantity(deducted)
                .shortageQuantity(shortage)
                .netDeficitAtCheck(netDeficitAtCheck)
                .status(r.getStatus() != null ? r.getStatus().getValue() : null)
                .lastMaterialOutId(r.getLastMaterialOutId())
                .resolvedAt(r.getResolvedAt())
                .resolvedByEmail(r.getResolvedByEmail())
                .notes(r.getNotes())
                .message(buildMessage(r, displayName, deducted, shortage, availableAtCheck, currentAvailableStock))
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .build();
    }

    private String buildMessage(
            OrderStockRequirement r,
            String displayName,
            int deducted,
            int shortage,
            int availableAtCheck,
            Integer currentAvailableStock) {
        if (r.getStatus() == null) {
            return r.getNotes();
        }
        return switch (r.getStatus()) {
            case DEDUCTED -> currentAvailableStock != null
                    ? "Auto-deducted " + deducted + " " + displayName + " for order " + r.getOrderNumber()
                            + ". Remaining stock: " + currentAvailableStock + "."
                    : "Auto-deducted " + deducted + " " + displayName + " for order " + r.getOrderNumber() + ".";
            case SHORTAGE -> availableAtCheck > 0
                    ? "Need " + shortage + " " + displayName + " for upcoming order " + r.getOrderNumber()
                            + " (Available at check: " + availableAtCheck + ", Deficit: "
                            + Math.max(0, shortage - availableAtCheck) + ")."
                    : "Need " + shortage + " " + displayName + " for upcoming order " + r.getOrderNumber() + ".";
            case PARTIAL -> "Deducted " + deducted + " " + displayName + ". Still need " + shortage
                    + " for upcoming order " + r.getOrderNumber() + ".";
            case FULFILLED -> "Fulfilled " + deducted + " " + displayName + " for order " + r.getOrderNumber() + ".";
            case REVERSED -> r.getNotes() != null ? r.getNotes() : "Allocation reversed.";
            case UNLINKED -> "Item not linked to catalog product; automatic stock check skipped.";
        };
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

    private String trimTo500(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }
}

package com.bentork.ev_system.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bentork.ev_system.dto.request.MaterialOutRequestDTO;
import com.bentork.ev_system.dto.response.MaterialOutResponseDTO;
import com.bentork.ev_system.enums.MaterialOutSourceType;
import com.bentork.ev_system.enums.StockTransactionType;
import com.bentork.ev_system.model.MaterialOut;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderItem;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.StockLedger;
import com.bentork.ev_system.repository.MaterialOutRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.StockLedgerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MaterialOutService {

    private final MaterialOutRepository materialOutRepository;
    private final ProductRepository productRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final InventoryStockService inventoryStockService;

    @Transactional
    public MaterialOutResponseDTO processMaterialOut(MaterialOutRequestDTO dto, String issuedByEmail) {
        if (dto.getQuantity() == null || dto.getQuantity() <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero");
        }

        // Acquire row-level lock on Product to prevent concurrent TOCTOU negative-stock races
        Product product = productRepository.findByIdWithLock(dto.getProductId())
                .orElseThrow(() -> new IllegalArgumentException("Product not found with id: " + dto.getProductId()));

        int availableStock = inventoryStockService.getAvailableStock(product.getId());

        MaterialOut savedMaterialOut = createMaterialOutWithLockedProduct(
                product,
                dto.getQuantity(),
                availableStock,
                MaterialOutSourceType.MANUAL_SCM,
                false,
                dto.getPurpose(),
                dto.getIssuedTo(),
                issuedByEmail,
                dto.getNotes(),
                null,
                null,
                null);

        return mapToResponse(savedMaterialOut);
    }

    /**
     * Single locked deduction path shared by manual SCM material-out, automatic order deduction,
     * shortage fulfillment, and production material consumption.
     * Caller MUST already hold a PESSIMISTIC_WRITE lock on {@code lockedProduct}.
     */
    @Transactional
    public MaterialOut createMaterialOutWithLockedProduct(
            Product lockedProduct,
            int quantity,
            int currentAvailableStock,
            MaterialOutSourceType sourceType,
            boolean autoDeducted,
            String purpose,
            String issuedTo,
            String issuedByEmail,
            String notes,
            Order referenceOrder,
            OrderItem referenceOrderItem,
            String idempotencyKey) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero");
        }
        if (quantity > currentAvailableStock) {
            throw new IllegalArgumentException(
                    "Insufficient stock. Available: " + currentAvailableStock + ", Requested: " + quantity);
        }

        MaterialOut materialOut = new MaterialOut();
        materialOut.setIssueNumber(generateIssueNumber());
        materialOut.setProduct(lockedProduct);
        materialOut.setQuantity(quantity);
        materialOut.setPurpose(purpose != null && !purpose.trim().isEmpty() ? purpose.trim() : "Material Out");
        materialOut.setIssuedTo(issuedTo != null && !issuedTo.trim().isEmpty() ? issuedTo.trim() : "Internal");
        materialOut.setIssuedByEmail(issuedByEmail != null && !issuedByEmail.trim().isEmpty() ? issuedByEmail.trim() : "system");
        materialOut.setIssueDate(LocalDate.now());
        materialOut.setSourceType(sourceType != null ? sourceType : MaterialOutSourceType.MANUAL_SCM);
        materialOut.setAutoDeducted(autoDeducted);
        if (referenceOrder != null) {
            materialOut.setReferenceOrderId(referenceOrder.getId());
            materialOut.setReferenceOrderNumber(referenceOrder.getOrderNumber());
        }
        if (referenceOrderItem != null) {
            materialOut.setReferenceOrderItemId(referenceOrderItem.getId());
        }
        if (idempotencyKey != null && !idempotencyKey.trim().isEmpty()) {
            materialOut.setIdempotencyKey(idempotencyKey.trim());
        }
        materialOut.setNotes(notes);

        MaterialOut savedMaterialOut = materialOutRepository.save(materialOut);

        StockLedger ledgerEntry = new StockLedger();
        ledgerEntry.setProduct(lockedProduct);
        ledgerEntry.setTransactionType(StockTransactionType.OUT);
        ledgerEntry.setQuantity(quantity);
        ledgerEntry.setReferenceId(savedMaterialOut.getIssueNumber());
        ledgerEntry.setTransactionDate(LocalDateTime.now());
        ledgerEntry.setCreatedByEmail(materialOut.getIssuedByEmail());
        stockLedgerRepository.save(ledgerEntry);

        return savedMaterialOut;
    }

    public List<MaterialOutResponseDTO> getAllMaterialOuts() {
        return materialOutRepository.findAll().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    public List<MaterialOutResponseDTO> getFilteredMaterialOuts(
            String sourceTypeStr,
            Long orderId,
            Long productId,
            Boolean autoDeducted,
            LocalDate fromDate,
            LocalDate toDate) {
        MaterialOutSourceType sourceType = null;
        if (sourceTypeStr != null && !sourceTypeStr.trim().isEmpty()) {
            sourceType = MaterialOutSourceType.fromString(sourceTypeStr);
            if (sourceType == null) {
                throw new IllegalArgumentException(
                        "Invalid sourceType: " + sourceTypeStr
                                + ". Allowed values: MANUAL_SCM, ORDER_AUTO, ORDER_SHORTAGE_FULFILL, PRODUCTION_USAGE");
            }
        }
        return materialOutRepository.findFiltered(sourceType, orderId, productId, autoDeducted, fromDate, toDate).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    public MaterialOutResponseDTO mapToResponse(MaterialOut materialOut) {
        MaterialOutResponseDTO dto = new MaterialOutResponseDTO();
        dto.setId(materialOut.getId());
        dto.setIssueNumber(materialOut.getIssueNumber());
        dto.setProduct(ProductService.toResponse(materialOut.getProduct()));
        dto.setQuantity(materialOut.getQuantity());
        dto.setPurpose(materialOut.getPurpose());
        dto.setIssuedTo(materialOut.getIssuedTo());
        dto.setIssuedByEmail(materialOut.getIssuedByEmail());
        dto.setIssueDate(materialOut.getIssueDate());
        dto.setSourceType(materialOut.getSourceType() != null
                ? materialOut.getSourceType().getValue()
                : MaterialOutSourceType.MANUAL_SCM.getValue());
        dto.setAutoDeducted(materialOut.isAutoDeducted());
        dto.setReferenceOrderId(materialOut.getReferenceOrderId());
        dto.setReferenceOrderNumber(materialOut.getReferenceOrderNumber());
        dto.setReferenceOrderItemId(materialOut.getReferenceOrderItemId());
        dto.setNotes(materialOut.getNotes());
        dto.setCreatedAt(materialOut.getCreatedAt());
        return dto;
    }

    private String generateIssueNumber() {
        return "MOUT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }
}

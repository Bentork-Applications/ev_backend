package com.bentork.ev_system.service;

import com.bentork.ev_system.util.PiiMaskingUtil;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bentork.ev_system.dto.request.CreateOrderDTO;
import com.bentork.ev_system.dto.request.OrderItemDTO;
import com.bentork.ev_system.dto.request.RecordPaymentDTO;
import com.bentork.ev_system.dto.request.ScmItemDTO;
import com.bentork.ev_system.dto.request.UpdateProductionStatusDTO;
import com.bentork.ev_system.dto.request.UpdateScmDetailsDTO;
import com.bentork.ev_system.dto.response.OrderItemResponse;
import com.bentork.ev_system.dto.response.OrderResponse;
import com.bentork.ev_system.dto.response.OrderStockRequirementResponseDTO;
import com.bentork.ev_system.dto.response.OrderTrackingResponseDTO;
import com.bentork.ev_system.enums.OrderStatus;
import com.bentork.ev_system.enums.PaymentStatus;
import com.bentork.ev_system.enums.ProductionStatus;
import com.bentork.ev_system.model.BatteryData;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderItem;
import com.bentork.ev_system.model.OrderPayment;
import com.bentork.ev_system.model.OrderTracking;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.User;
import com.bentork.ev_system.repository.BatteryDataRepository;
import com.bentork.ev_system.repository.OrderItemRepository;
import com.bentork.ev_system.repository.OrderPaymentRepository;
import com.bentork.ev_system.repository.OrderRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.UserRepository;
import com.bentork.ev_system.service.interfaces.IUserNotificationService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderPaymentRepository orderPaymentRepository;
    private final BatteryDataRepository batteryDataRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final IUserNotificationService userNotificationService;
    private final OrderStockAllocationService orderStockAllocationService;

    // ==================== SALES ADMIN METHODS ====================

    /**
     * Create a new order (Sales Admin only).
     */
    @Transactional
    public OrderResponse createOrder(CreateOrderDTO dto, String salesAdminEmail) {
        Order order = new Order();
        order.setOrderNumber(generateOrderNumber());
        order.setOrderStatus(OrderStatus.SALES_REGISTERED.getValue());
        order.setProductionStatus(ProductionStatus.CONFIRM.getValue());
        order.setCreatedByAdminEmail(salesAdminEmail);

        User assignedUser = applySalesOrderDetails(order, dto);

        // Build order items from DTO
        populateOrderItems(order, dto.getOrderItems());

        // Auto-compute payment status and trigger production if fully paid
        updatePaymentStatusAndTriggerProduction(order);

        Order saved = orderRepository.save(order);
        orderStockAllocationService.allocateForOrder(saved, salesAdminEmail);
        log.info("Order {} created by Sales Admin {}", saved.getOrderNumber(), PiiMaskingUtil.maskEmail(salesAdminEmail));

        userNotificationService.createNotification(assignedUser.getId(),
                "Order Created",
                "Your order " + saved.getOrderNumber() + " has been registered.",
                "ORDER_UPDATE");

        return mapToResponse(saved);
    }

    /**
     * Get orders created by the current Sales Admin.
     */
    public List<OrderResponse> getSalesAdminOrders(String salesAdminEmail) {
        return mapOrdersToResponses(orderRepository.findByCreatedByAdminEmailOrderByCreatedAtDesc(salesAdminEmail));
    }

    /**
     * Get a specific order detail for Sales Admin (must be the creator).
     */
    public OrderResponse getSalesAdminOrderDetail(Long orderId, String salesAdminEmail) {
        Order order = findOrderById(orderId);
        if (!hasSuperAdminAuthority() && !order.getCreatedByAdminEmail().equals(salesAdminEmail)) {
            throw new IllegalArgumentException("You do not have access to this order");
        }
        return mapToResponse(order);
    }

    /**
     * Update sales-stage fields on an order (Sales Admin only, must be the creator, or Super Admin).
     */
    @Transactional
    public OrderResponse updateSalesOrder(Long orderId, CreateOrderDTO dto, String salesAdminEmail) {
        Order order = findOrderById(orderId);

        // Verify permissions and status
        if (!hasSuperAdminAuthority() && !order.getCreatedByAdminEmail().equals(salesAdminEmail)) {
            throw new IllegalArgumentException("You can only edit orders you created");
        }
        if (!OrderStatus.SALES_REGISTERED.getValue().equals(order.getOrderStatus())) {
            throw new IllegalArgumentException("Cannot update order that has moved past sales stage");
        }

        applySalesOrderDetails(order, dto);

        // Reverse any prior auto-deducted stock or pending shortage before replacing items
        orderStockAllocationService.reverseAllocationsForOrder(
                order, salesAdminEmail, "Order updated — items replaced");

        // Replace order items
        order.getOrderItems().clear();
        populateOrderItems(order, dto.getOrderItems());

        // Auto-compute payment status and trigger production if fully paid
        updatePaymentStatusAndTriggerProduction(order);

        Order saved = orderRepository.save(order);
        orderStockAllocationService.allocateForOrder(saved, salesAdminEmail);
        log.info("Order {} updated by Sales Admin {}", saved.getOrderNumber(), PiiMaskingUtil.maskEmail(salesAdminEmail));

        return mapToResponse(saved);
    }

    /**
     * Cancel a non-terminal order and reverse any deducted stock or open shortage records.
     */
    @Transactional
    public OrderResponse cancelOrder(Long orderId, String reason, String adminEmail) {
        Order order = findOrderById(orderId);
        if (!hasSuperAdminAuthority() && !hasAnyAuthority("SCM_ADMIN")
                && !order.getCreatedByAdminEmail().equals(adminEmail)) {
            throw new IllegalArgumentException("You do not have permission to cancel this order");
        }

        OrderStatus current = OrderStatus.fromString(order.getOrderStatus());
        if (!OrderStatus.isValidTransition(current, OrderStatus.CANCELLED)) {
            throw new IllegalArgumentException(
                    "Cannot cancel order in terminal status: " + order.getOrderStatus());
        }

        order.setOrderStatus(OrderStatus.CANCELLED.getValue());
        String trimmedReason = (reason != null && !reason.trim().isEmpty()) ? reason.trim() : "Order cancelled";
        OrderTracking tracking = new OrderTracking();
        tracking.setOrder(order);
        tracking.setStatus(OrderStatus.CANCELLED.getValue());
        tracking.setDescription(trimmedReason);
        tracking.setCreatedByAdminEmail(adminEmail);
        tracking.setTrackingTimestamp(LocalDateTime.now());
        order.getTrackingUpdates().add(tracking);

        Order saved = orderRepository.save(order);
        orderStockAllocationService.reverseAllocationsForOrder(saved, adminEmail, trimmedReason);
        log.info("Order {} cancelled by {}. Reason: {}", saved.getOrderNumber(),
                PiiMaskingUtil.maskEmail(adminEmail), trimmedReason);

        notifyAssignedUserSafely(saved.getAssignedUserId(),
                saved.getOrderNumber(),
                "Order Cancelled",
                "Your order " + saved.getOrderNumber() + " has been cancelled.");

        return mapToResponse(saved);
    }

    // ==================== PRODUCTION ADMIN METHODS ====================

    /**
     * Get all orders that are in production pipeline (confirm, in_progress, testing).
     */
    public List<OrderResponse> getProductionOrders() {
        List<String> productionStatuses = Arrays.asList(
                ProductionStatus.CONFIRM.getValue(),
                ProductionStatus.IN_PROGRESS.getValue(),
                ProductionStatus.TESTING.getValue()
        );
        return mapOrdersToResponses(orderRepository.findByProductionStatusInOrderByCreatedAtDesc(productionStatuses));
    }

    /**
     * Get all completed order history for Production Admin.
     * Returns orders where production status is COMPLETED (i.e., orders that have
     * finished the production pipeline and moved on to SCM or dispatch).
     */
    public List<OrderResponse> getCompletedProductionOrders() {
        return mapOrdersToResponses(orderRepository.findByProductionStatusOrderByCreatedAtDesc(
                ProductionStatus.COMPLETED.getValue()));
    }

    /**
     * Get a specific order detail for Production Admin.
     */
    public OrderResponse getProductionOrderDetail(Long orderId) {
        Order order = findOrderById(orderId);
        return mapToResponse(order);
    }

    /**
     * Update production status only (Production Admin only).
     * Enforces valid transitions: PENDING -> IN_PROGRESS -> COMPLETED.
     * When COMPLETED, automatically sets orderStatus to PRODUCTION_COMPLETE.
     */
    @Transactional
    public OrderResponse updateProductionStatus(Long orderId, UpdateProductionStatusDTO dto, String productionAdminEmail) {
        Order order = findOrderById(orderId);

        ProductionStatus currentProdStatus = ProductionStatus.fromString(order.getProductionStatus());
        ProductionStatus targetProdStatus = ProductionStatus.fromString(dto.getProductionStatus());

        if (targetProdStatus == null) {
            throw new IllegalArgumentException("Unknown production status: " + dto.getProductionStatus());
        }

        if (!ProductionStatus.isValidTransition(currentProdStatus, targetProdStatus)) {
            throw new IllegalArgumentException("Invalid production status transition from '"
                    + order.getProductionStatus() + "' to '" + dto.getProductionStatus() + "'");
        }

        // Update production status
        order.setProductionStatus(targetProdStatus.getValue());
        order.setProductionUpdatedByEmail(productionAdminEmail);

        // Update overall order status based on production status
        if (targetProdStatus == ProductionStatus.IN_PROGRESS || targetProdStatus == ProductionStatus.TESTING) {
            order.setOrderStatus(OrderStatus.IN_PRODUCTION.getValue());
        } else if (targetProdStatus == ProductionStatus.COMPLETED) {
            order.setOrderStatus(OrderStatus.PRODUCTION_COMPLETE.getValue());
            order.setProductionCompletedAt(LocalDateTime.now());
        }

        Order saved = orderRepository.save(order);
        log.info("Order {} production status updated to '{}' by Production Admin {}",
                orderId, targetProdStatus.getValue(), PiiMaskingUtil.maskEmail(productionAdminEmail));

        notifyAssignedUserSafely(saved.getAssignedUserId(),
                saved.getOrderNumber(),
                "Production Update",
                "Your order " + saved.getOrderNumber() + " is now in production status: " + targetProdStatus.getValue() + ".");

        return mapToResponse(saved);
    }

    // ==================== SCM ADMIN METHODS ====================

    /**
     * Get all orders where production is completed (ready for SCM processing, processed, dispatched, or delivered).
     */
    public List<OrderResponse> getScmOrders() {
        return getScmOrders(null);
    }

    /**
     * Get SCM-visible orders, optionally filtered by a single SCM lifecycle status.
     */
    public List<OrderResponse> getScmOrders(String statusFilter) {
        List<String> allowedScmStatuses = Arrays.asList(
                OrderStatus.PRODUCTION_COMPLETE.getValue(),
                OrderStatus.SCM_COMPLETE.getValue(),
                OrderStatus.DISPATCHED.getValue(),
                OrderStatus.DELIVERED.getValue()
        );
        if (statusFilter != null && !statusFilter.trim().isEmpty()) {
            OrderStatus parsed = OrderStatus.fromString(statusFilter);
            if (parsed == null || !allowedScmStatuses.contains(parsed.getValue())) {
                throw new IllegalArgumentException(
                        "Invalid SCM status filter: " + statusFilter
                                + ". Allowed values: production_complete, scm_complete, dispatched, delivered");
            }
            return mapOrdersToResponses(orderRepository.findByOrderStatusInOrderByCreatedAtDesc(List.of(parsed.getValue())));
        }
        return mapOrdersToResponses(orderRepository.findByOrderStatusInOrderByCreatedAtDesc(allowedScmStatuses));
    }

    /**
     * Get a specific order detail for SCM Admin.
     */
    public OrderResponse getScmOrderDetail(Long orderId) {
        Order order = findOrderById(orderId);

        // Verify the order is in production-complete state
        if (!ProductionStatus.COMPLETED.matches(order.getProductionStatus())) {
            throw new IllegalArgumentException("Order is not yet production-complete. Current production status: " + order.getProductionStatus());
        }

        return mapToResponse(order);
    }

    /**
     * Fill SCM details and mark order as SCM_COMPLETE (SCM Admin only).
     * Accepts per-item warranty and barcodes via ScmItemDTO.
     * Creates BatteryData records for each barcode with item-specific full & service warranties.
     * Order-level warranty is set to the max across all items for summary.
     */
    @Transactional
    public OrderResponse updateScmDetails(Long orderId, UpdateScmDetailsDTO dto, String scmAdminEmail) {
        Order order = findOrderById(orderId);

        // Verify the order is in production-complete state
        OrderStatus currentStatus = OrderStatus.fromString(order.getOrderStatus());
        if (currentStatus != OrderStatus.PRODUCTION_COMPLETE) {
            throw new IllegalArgumentException("SCM details can only be filled when order status is PRODUCTION_COMPLETE. Current status: " + order.getOrderStatus());
        }

        if (dto.getItems() == null || dto.getItems().isEmpty()) {
            throw new IllegalArgumentException("At least one item is required");
        }
        if (order.getOrderItems() == null || order.getOrderItems().isEmpty()) {
            throw new IllegalArgumentException("Order has no line items to assign SCM details");
        }

        String invoiceNumber = dto.getInvoiceNumber() != null ? dto.getInvoiceNumber().trim() : "";
        String trackingId = dto.getTrackingId() != null ? dto.getTrackingId().trim() : "";
        if (invoiceNumber.isEmpty()) {
            throw new IllegalArgumentException("Invoice number is required");
        }
        if (trackingId.isEmpty()) {
            throw new IllegalArgumentException("Tracking ID is required");
        }

        LocalDate orderWarrantyStart = parseIsoDate(dto.getWarrantyStartDate(), "warrantyStartDate", false);
        LocalDate orderWarrantyEnd = parseIsoDate(dto.getWarrantyEndDate(), "warrantyEndDate", false);
        validateWarrantyRange(orderWarrantyStart, orderWarrantyEnd, "order");

        List<BatteryData> batteryDataList = new ArrayList<>();
        List<String> allBarcodes = new ArrayList<>();
        Set<Long> seenOrderItemIds = new HashSet<>();
        Set<String> seenBarcodes = new HashSet<>();
        int maxServiceWarranty = 0;
        int maxFullWarranty = 0;
        int totalBarcodesProvided = 0;

        for (ScmItemDTO scmItem : dto.getItems()) {
            if (scmItem.getOrderItemId() == null) {
                throw new IllegalArgumentException("Order item ID is required");
            }
            if (!seenOrderItemIds.add(scmItem.getOrderItemId())) {
                throw new IllegalArgumentException("Duplicate order item ID in request: " + scmItem.getOrderItemId());
            }
            if (scmItem.getServiceWarrantyMonths() == null || scmItem.getServiceWarrantyMonths() < 0) {
                throw new IllegalArgumentException("Service warranty months must be 0 or more");
            }
            if (scmItem.getFullWarrantyMonths() == null || scmItem.getFullWarrantyMonths() < 0) {
                throw new IllegalArgumentException("Full warranty months must be 0 or more");
            }
            if (scmItem.getBarcodes() == null || scmItem.getBarcodes().isEmpty()) {
                throw new IllegalArgumentException("At least one barcode is required for order item ID: " + scmItem.getOrderItemId());
            }

            // Validate the order item exists and belongs to this order
            OrderItem orderItem = orderItemRepository.findById(scmItem.getOrderItemId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Order item not found with ID: " + scmItem.getOrderItemId()));

            if (!orderItem.getOrder().getId().equals(order.getId())) {
                throw new IllegalArgumentException(
                        "Order item " + scmItem.getOrderItemId() + " does not belong to order " + orderId);
            }

            // Validate barcode count matches item quantity
            if (scmItem.getBarcodes().size() != orderItem.getQuantity()) {
                throw new IllegalArgumentException(
                        "Number of barcodes (" + scmItem.getBarcodes().size()
                        + ") does not match quantity (" + orderItem.getQuantity()
                        + ") for item '" + orderItem.getProductDetails() + "'");
            }

            // Trim, reject blank/duplicate barcodes, and check existing BatteryData uniqueness
            List<String> normalizedBarcodes = new ArrayList<>(scmItem.getBarcodes().size());
            for (String rawBarcode : scmItem.getBarcodes()) {
                if (rawBarcode == null || rawBarcode.trim().isEmpty()) {
                    throw new IllegalArgumentException(
                            "Barcode cannot be blank for item '" + orderItem.getProductDetails() + "'");
                }
                String barcode = rawBarcode.trim();
                if (!seenBarcodes.add(barcode)) {
                    throw new IllegalArgumentException("Duplicate barcode in request: " + barcode);
                }
                if (batteryDataRepository.existsByBarcode(barcode)) {
                    throw new IllegalArgumentException("Battery with barcode '" + barcode + "' already exists");
                }
                normalizedBarcodes.add(barcode);
            }

            // Parse and validate per-item warranty dates
            LocalDate itemStart = parseIsoDate(scmItem.getWarrantyStartDate(), "items.warrantyStartDate", false);
            LocalDate itemEnd = parseIsoDate(scmItem.getWarrantyEndDate(), "items.warrantyEndDate", false);
            validateWarrantyRange(itemStart, itemEnd, "order item '" + orderItem.getProductDetails() + "'");

            int fullMonths = scmItem.getFullWarrantyMonths();
            int serviceMonths = scmItem.getServiceWarrantyMonths();
            int itemTotalWarranty = serviceMonths + fullMonths;

            LocalDate fullStartDate = itemStart != null
                    ? itemStart
                    : (orderWarrantyStart != null ? orderWarrantyStart : LocalDate.now());
            if (itemStart == null && orderWarrantyStart != null && itemEnd != null) {
                validateWarrantyRange(orderWarrantyStart, itemEnd, "order item '" + orderItem.getProductDetails() + "'");
            }
            LocalDate fullEndDate = itemEnd != null ? itemEnd : fullStartDate.plusMonths(fullMonths);
            if (itemStart == null && orderWarrantyStart == null && itemEnd != null && fullStartDate.isAfter(fullEndDate)) {
                fullStartDate = fullEndDate;
            }

            // Service warranty extends sequentially beyond full warranty (matches BatteryData model contract)
            LocalDate serviceStartDate = serviceMonths > 0 ? fullEndDate : null;
            LocalDate serviceEndDate = serviceMonths > 0 ? fullEndDate.plusMonths(serviceMonths) : null;

            // Set per-item warranty and normalized barcodes
            orderItem.setServiceWarrantyMonths(serviceMonths);
            orderItem.setFullWarrantyMonths(fullMonths);
            orderItem.setTotalWarrantyMonths(itemTotalWarranty);
            orderItem.setBarcodes(String.join(",", normalizedBarcodes));
            orderItem.setWarrantyStartDate(fullStartDate);
            orderItem.setWarrantyEndDate(fullEndDate);

            // Track max warranty for order-level summary
            maxServiceWarranty = Math.max(maxServiceWarranty, serviceMonths);
            maxFullWarranty = Math.max(maxFullWarranty, fullMonths);

            // Collect all barcodes
            allBarcodes.addAll(normalizedBarcodes);
            totalBarcodesProvided += normalizedBarcodes.size();

            // Create BatteryData records with item-specific full and service warranties
            for (String barcode : normalizedBarcodes) {
                BatteryData batteryData = new BatteryData();
                batteryData.setCustomerName(order.getCustomerName());
                batteryData.setProductDetails(orderItem.getProductDetails());
                batteryData.setInvoiceNumber(invoiceNumber);
                batteryData.setBarcode(barcode);
                batteryData.setWarrantyStartDate(fullStartDate);
                batteryData.setWarrantyEndDate(fullEndDate);
                batteryData.setServiceWarrantyStartDate(serviceStartDate);
                batteryData.setServiceWarrantyEndDate(serviceEndDate);
                batteryData.setCreatedByAdminEmail(scmAdminEmail);
                batteryDataList.add(batteryData);
            }
        }

        // Ensure every OrderItem belonging to the order was provided
        if (seenOrderItemIds.size() != order.getOrderItems().size()) {
            throw new IllegalArgumentException(
                    "SCM details must be provided for all order items ("
                    + order.getOrderItems().size() + " expected, "
                    + seenOrderItemIds.size() + " provided).");
        }

        // Validate total barcodes match total order quantity
        int expectedQuantity = order.getTotalQuantity();
        if (expectedQuantity == 0) expectedQuantity = 1;
        if (totalBarcodesProvided != expectedQuantity) {
            throw new IllegalArgumentException(
                    "Total barcodes provided (" + totalBarcodesProvided
                    + ") does not match total order quantity (" + expectedQuantity + ").");
        }

        // Fill order-level SCM fields
        order.setInvoiceNumber(invoiceNumber);
        order.setBarcode(String.join(",", allBarcodes));
        order.setServiceWarrantyMonths(maxServiceWarranty);
        order.setFullWarrantyMonths(maxFullWarranty);
        order.setTotalWarrantyMonths(maxServiceWarranty + maxFullWarranty);
        order.setTrackingId(trackingId);

        if (orderWarrantyStart != null) {
            order.setWarrantyStartDate(orderWarrantyStart);
        }
        if (orderWarrantyEnd != null) {
            order.setWarrantyEndDate(orderWarrantyEnd);
        }

        order.setScmUpdatedByEmail(scmAdminEmail);
        order.setOrderStatus(OrderStatus.SCM_COMPLETE.getValue());
        order.setScmCompletedAt(LocalDateTime.now());

        Order saved = orderRepository.save(order);
        batteryDataRepository.saveAll(batteryDataList);

        log.info("Order {} SCM details filled by SCM Admin {}. Created {} BatteryData records.",
                orderId, PiiMaskingUtil.maskEmail(scmAdminEmail), totalBarcodesProvided);

        notifyAssignedUserSafely(saved.getAssignedUserId(),
                saved.getOrderNumber(),
                "SCM Processing Complete",
                "Your order " + saved.getOrderNumber() + " has been processed for shipping.");

        return mapToResponse(saved);
    }

    /**
     * Mark an SCM-complete order as dispatched (SCM Admin only).
     */
    @Transactional
    public OrderResponse markDispatched(Long orderId, String scmAdminEmail) {
        Order order = findOrderById(orderId);

        OrderStatus currentStatus = OrderStatus.fromString(order.getOrderStatus());
        if (currentStatus != OrderStatus.SCM_COMPLETE) {
            throw new IllegalArgumentException("Order can only be dispatched when status is SCM_COMPLETE. Current status: " + order.getOrderStatus());
        }

        order.setOrderStatus(OrderStatus.DISPATCHED.getValue());
        order.setDispatchedAt(LocalDateTime.now());
        order.setScmUpdatedByEmail(scmAdminEmail);

        OrderTracking tracking = new OrderTracking();
        tracking.setOrder(order);
        tracking.setStatus("dispatched");
        tracking.setDescription(order.getTrackingId() != null && !order.getTrackingId().isBlank()
                ? "Order dispatched (Tracking ID: " + order.getTrackingId() + ")"
                : "Order dispatched");
        tracking.setCreatedByAdminEmail(scmAdminEmail);
        tracking.setTrackingTimestamp(LocalDateTime.now());
        order.getTrackingUpdates().add(tracking);

        Order saved = orderRepository.save(order);
        log.info("Order {} marked as DISPATCHED by SCM Admin {}", orderId, PiiMaskingUtil.maskEmail(scmAdminEmail));

        notifyAssignedUserSafely(saved.getAssignedUserId(),
                saved.getOrderNumber(),
                "Order Dispatched",
                "Your order " + saved.getOrderNumber() + " has been dispatched!");

        return mapToResponse(saved);
    }

    /**
     * Admin marks a dispatched order as delivered (SCM Admin / Super Admin).
     * This is the admin-side counterpart to user's confirmDelivery().
     */
    @Transactional
    public OrderResponse markDelivered(Long orderId, String adminNotes, String scmAdminEmail) {
        Order order = findOrderById(orderId);

        OrderStatus currentStatus = OrderStatus.fromString(order.getOrderStatus());
        if (currentStatus != OrderStatus.DISPATCHED) {
            throw new IllegalArgumentException(
                    "Order can only be marked as delivered when status is DISPATCHED. Current status: "
                            + order.getOrderStatus());
        }

        order.setOrderStatus(OrderStatus.DELIVERED.getValue());
        order.setDeliveredAt(LocalDateTime.now());
        order.setScmUpdatedByEmail(scmAdminEmail);

        // Add a tracking update for audit trail
        OrderTracking tracking = new OrderTracking();
        tracking.setOrder(order);
        tracking.setStatus("delivered");
        String trimmedNotes = (adminNotes != null && !adminNotes.trim().isEmpty()) ? adminNotes.trim() : null;
        tracking.setDescription(trimmedNotes != null ? "Admin confirmed delivery: " + trimmedNotes
                : "Admin confirmed delivery");
        tracking.setCreatedByAdminEmail(scmAdminEmail);
        tracking.setTrackingTimestamp(LocalDateTime.now());
        order.getTrackingUpdates().add(tracking);

        Order saved = orderRepository.save(order);
        log.info("Order {} marked as DELIVERED by Admin {}", orderId, PiiMaskingUtil.maskEmail(scmAdminEmail));

        notifyAssignedUserSafely(saved.getAssignedUserId(),
                saved.getOrderNumber(),
                "Order Delivered",
                "Your order " + saved.getOrderNumber() + " has been confirmed as delivered.");

        return mapToResponse(saved);
    }

    // ==================== SALES ADMIN — RECORD PAYMENT ====================

    /**
     * Record a payment against an existing order (Sales Admin only, must be the creator).
     * Increments the receivedAmount by the given payment amount.
     * Auto-computes pendingAmount and paymentStatus.
     * If pendingAmount reaches zero, auto-triggers production.
     */
    @Transactional
    public OrderResponse recordPayment(Long orderId, RecordPaymentDTO dto, String salesAdminEmail) {
        Order order = findOrderById(orderId);

        // Verify permissions
        if (!hasSuperAdminAuthority() && !order.getCreatedByAdminEmail().equals(salesAdminEmail)) {
            throw new IllegalArgumentException("You can only record payments on orders you created");
        }

        // Validate not overpaying
        double newReceived = order.getReceivedAmount() + dto.getAmount();
        if (newReceived > order.getTotalInvoiceAmount()) {
            throw new IllegalArgumentException(
                    "Payment of " + dto.getAmount() + " exceeds remaining pending amount of " + order.getPendingAmount());
        }

        order.setReceivedAmount(newReceived);
        order.setPendingAmount(order.getTotalInvoiceAmount() - newReceived);

        // Auto-compute payment status and trigger production if fully paid
        updatePaymentStatusAndTriggerProduction(order);

        Order saved = orderRepository.save(order);

        OrderPayment payment = new OrderPayment();
        payment.setOrder(saved);
        payment.setAmount(dto.getAmount());
        payment.setPaymentMethod(dto.getPaymentMethod() != null && !dto.getPaymentMethod().trim().isEmpty()
                ? dto.getPaymentMethod().trim() : null);
        payment.setReferenceNumber(dto.getReferenceNumber() != null && !dto.getReferenceNumber().trim().isEmpty()
                ? dto.getReferenceNumber().trim() : null);
        payment.setNotes(dto.getNotes() != null && !dto.getNotes().trim().isEmpty()
                ? dto.getNotes().trim() : null);
        payment.setRecordedByAdminEmail(salesAdminEmail);
        payment.setRecordedAt(LocalDateTime.now());
        orderPaymentRepository.save(payment);
        log.info("Order {} payment of {} recorded by Sales Admin {}. New received: {}, pending: {}",
                saved.getOrderNumber(), dto.getAmount(), salesAdminEmail,
                saved.getReceivedAmount(), saved.getPendingAmount());

        notifyAssignedUserSafely(saved.getAssignedUserId(),
                saved.getOrderNumber(),
                "Payment Received",
                "Payment of " + dto.getAmount() + " recorded for order " + saved.getOrderNumber()
                        + ". Pending: " + saved.getPendingAmount());

        return mapToResponse(saved);
    }

    // ==================== SHARED METHODS ====================

    /**
     * Get all orders assigned to the currently logged-in user.
     */
    public List<OrderResponse> getUserOrders(String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        return mapOrdersToResponses(orderRepository.findByAssignedUserIdOrderByCreatedAtDesc(user.getId()));
    }

    /**
     * Get a specific order detail for the user (must match assigned user ID).
     */
    public OrderResponse getUserOrderDetail(Long orderId, String userEmail) {
        Order order = findOrderById(orderId);
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        if (!user.getId().equals(order.getAssignedUserId())) {
            throw new IllegalArgumentException("You do not have access to this order.");
        }

        return mapToResponse(order);
    }

    /**
     * User confirms delivery of their dispatched order.
     */
    @Transactional
    public OrderResponse confirmDelivery(Long orderId, String userEmail) {
        Order order = findOrderById(orderId);
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        if (!user.getId().equals(order.getAssignedUserId())) {
            throw new IllegalArgumentException("You do not have access to this order.");
        }

        OrderStatus currentStatus = OrderStatus.fromString(order.getOrderStatus());
        if (currentStatus != OrderStatus.DISPATCHED) {
            throw new IllegalArgumentException("Only dispatched orders can be confirmed as delivered. Current status: " + order.getOrderStatus());
        }

        order.setOrderStatus(OrderStatus.DELIVERED.getValue());
        order.setDeliveredAt(LocalDateTime.now());

        Order saved = orderRepository.save(order);
        log.info("Order {} confirmed as DELIVERED by User {}", orderId, PiiMaskingUtil.maskEmail(userEmail));

        return mapToResponse(saved);
    }

    /**
     * Get all orders (for ADMIN role — super admin view).
     */
    public List<OrderResponse> getAllOrders() {
        return mapOrdersToResponses(orderRepository.findAllByOrderByCreatedAtDesc());
    }

    /**
     * Get a specific order detail (any authorized admin).
     */
    public OrderResponse getOrderDetail(Long orderId) {
        return mapToResponse(findOrderById(orderId));
    }

    // ==================== PRIVATE HELPERS ====================

    private Order findOrderById(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found with ID: " + orderId));
    }

    private void notifyAssignedUserSafely(Long assignedUserId, String orderNumber, String title, String message) {
        if (assignedUserId == null) {
            log.warn("Skipping '{}' notification for order {}: assignedUserId is null", title, orderNumber);
            return;
        }
        try {
            userNotificationService.createNotification(assignedUserId, title, message, "ORDER_UPDATE");
        } catch (Exception e) {
            log.warn("Failed to send '{}' notification for order {} to user {}: {}",
                    title, orderNumber, assignedUserId, e.getMessage());
        }
    }

    private String normalizeOrderMobile(String rawMobile) {
        if (rawMobile == null) {
            return null;
        }
        String digits = rawMobile.replaceAll("[^0-9]", "");
        if (digits.length() == 12 && digits.startsWith("91")) {
            return digits.substring(2);
        }
        return rawMobile.trim();
    }

    private boolean hasSuperAdminAuthority() {
        return hasAnyAuthority("ADMIN");
    }

    private boolean hasAnyAuthority(String... roles) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return false;
        }
        Set<String> allowed = Set.of(roles);
        return auth.getAuthorities().stream()
                .anyMatch(a -> allowed.contains(a.getAuthority()));
    }

    private String generateOrderNumber() {
        String datePart = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String randomPart = String.format("%04d", (int) (Math.random() * 10000));
        return "ORD-" + datePart + "-" + randomPart;
    }

    /**
     * Auto-computes paymentStatus based on amounts and triggers production if fully paid.
     * - receivedAmount == 0 → PENDING
     * - receivedAmount > 0 && pendingAmount > 0 → PARTIAL
     * - pendingAmount <= 0 → PAID → auto-move to IN_PRODUCTION if still in SALES_REGISTERED
     */
    private void updatePaymentStatusAndTriggerProduction(Order order) {
        if (order.getPendingAmount() <= 0) {
            order.setPaymentStatus(PaymentStatus.PAID.getValue());
            // Auto-trigger production if still in sales_registered
            if (OrderStatus.SALES_REGISTERED.matches(order.getOrderStatus())) {
                order.setOrderStatus(OrderStatus.IN_PRODUCTION.getValue());
                log.info("Order {} auto-moved to IN_PRODUCTION (fully paid)", order.getOrderNumber());
            }
        } else if (order.getReceivedAmount() > 0) {
            order.setPaymentStatus(PaymentStatus.PARTIAL.getValue());
        } else {
            order.setPaymentStatus(PaymentStatus.PENDING.getValue());
        }
    }

    private User applySalesOrderDetails(Order order, CreateOrderDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Order payload is required");
        }
        if (dto.getAssignedUserId() == null) {
            throw new IllegalArgumentException("Assigned User ID is required");
        }
        if (dto.getCustomerName() == null || dto.getCustomerName().trim().isEmpty()) {
            throw new IllegalArgumentException("Customer name is required");
        }
        if (dto.getPiNumber() == null || dto.getPiNumber().trim().isEmpty()) {
            throw new IllegalArgumentException("P.I. Number is required");
        }
        if (dto.getOrderItems() == null || dto.getOrderItems().isEmpty()) {
            throw new IllegalArgumentException("At least one product item is required");
        }
        if (dto.getTotalInvoiceAmount() == null || dto.getTotalInvoiceAmount() <= 0) {
            throw new IllegalArgumentException("Total invoice amount must be greater than zero");
        }

        LocalDate deliveryDate = parseIsoDate(dto.getExpectedDeliveryDate(), "expectedDeliveryDate", true);

        User assignedUser = userRepository.findById(dto.getAssignedUserId())
                .orElseThrow(() -> new IllegalArgumentException("Assigned user ID not found in database"));
        if (Boolean.FALSE.equals(assignedUser.getActive())) {
            throw new IllegalArgumentException("Assigned user account is deactivated");
        }

        double receivedAmount = (dto.getReceivedAmount() != null) ? dto.getReceivedAmount() : 0.0;
        if (receivedAmount < 0) {
            throw new IllegalArgumentException("Received amount cannot be negative");
        }
        if (receivedAmount > dto.getTotalInvoiceAmount()) {
            throw new IllegalArgumentException("Received amount cannot exceed total invoice amount");
        }

        LocalDate warrantyStart = parseIsoDate(dto.getWarrantyStartDate(), "warrantyStartDate", false);
        LocalDate warrantyEnd = parseIsoDate(dto.getWarrantyEndDate(), "warrantyEndDate", false);
        validateWarrantyRange(warrantyStart, warrantyEnd, "order");

        order.setAssignedUserId(assignedUser.getId());
        order.setCustomerName(dto.getCustomerName().trim());
        order.setPiNumber(dto.getPiNumber().trim());
        order.setMobileNumber(normalizeOrderMobile(dto.getMobileNumber()));
        order.setExpectedDeliveryDate(deliveryDate);
        order.setTotalInvoiceAmount(dto.getTotalInvoiceAmount());
        order.setReceivedAmount(receivedAmount);
        order.setPendingAmount(dto.getTotalInvoiceAmount() - receivedAmount);
        order.setPriority(dto.getPriority() != null ? dto.getPriority().trim() : "medium");
        order.setWarrantyStartDate(warrantyStart);
        order.setWarrantyEndDate(warrantyEnd);

        return assignedUser;
    }

    private LocalDate parseIsoDate(String rawDate, String fieldName, boolean required) {
        if (rawDate == null || rawDate.trim().isEmpty()) {
            if (required) {
                throw new IllegalArgumentException(fieldName + " is required. Use yyyy-MM-dd format.");
            }
            return null;
        }
        try {
            return LocalDate.parse(rawDate.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid date format for " + fieldName + ". Use yyyy-MM-dd format.");
        }
    }

    private void validateWarrantyRange(LocalDate startDate, LocalDate endDate, String scope) {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalArgumentException(
                    "warrantyEndDate cannot be before warrantyStartDate for " + scope);
        }
    }

    /**
     * Populates OrderItem entities from DTOs and sets legacy fields for backward compat.
     */
    private void populateOrderItems(Order order, List<OrderItemDTO> itemDTOs) {
        if (itemDTOs == null || itemDTOs.isEmpty()) {
            throw new IllegalArgumentException("At least one product item is required");
        }
        int totalQuantity = 0;
        for (OrderItemDTO itemDTO : itemDTOs) {
            if (itemDTO.getProductDetails() == null || itemDTO.getProductDetails().trim().isEmpty()) {
                throw new IllegalArgumentException("Product details are required");
            }
            if (itemDTO.getQuantity() == null || itemDTO.getQuantity() < 1) {
                throw new IllegalArgumentException("Quantity must be at least 1");
            }
            String productDetails = itemDTO.getProductDetails().trim();
            OrderItem item = new OrderItem(order, productDetails, itemDTO.getQuantity());
            if (itemDTO.getProductId() != null) {
                Product product = productRepository.findById(itemDTO.getProductId())
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Product not found with ID: " + itemDTO.getProductId()));
                if (!product.isActive()) {
                    throw new IllegalArgumentException(
                            "Cannot add inactive product to order: " + product.getName());
                }
                item.setProduct(product);
            }
            LocalDate itemStart = parseIsoDate(itemDTO.getWarrantyStartDate(), "orderItems.warrantyStartDate", false);
            LocalDate itemEnd = parseIsoDate(itemDTO.getWarrantyEndDate(), "orderItems.warrantyEndDate", false);
            validateWarrantyRange(itemStart, itemEnd, "order item '" + productDetails + "'");
            item.setWarrantyStartDate(itemStart);
            item.setWarrantyEndDate(itemEnd);
            order.getOrderItems().add(item);
            totalQuantity += itemDTO.getQuantity();
        }
        // Populate legacy fields from the items
        order.setProductDetails(itemDTOs.get(0).getProductDetails().trim());
        order.setQuantity(totalQuantity);
    }

    private List<OrderResponse> mapOrdersToResponses(List<Order> orders) {
        if (orders == null || orders.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> orderIds = orders.stream()
                .map(Order::getId)
                .filter(id -> id != null)
                .collect(Collectors.toList());
        Map<Long, List<OrderStockRequirementResponseDTO>> allocationsByOrderId =
                orderIds.isEmpty() ? Collections.emptyMap() : orderStockAllocationService.getAllocationsByOrderIds(orderIds);
        return orders.stream()
                .map(order -> mapToResponse(order, allocationsByOrderId.getOrDefault(order.getId(), Collections.emptyList())))
                .collect(Collectors.toList());
    }

    private OrderResponse mapToResponse(Order order) {
        List<OrderStockRequirementResponseDTO> allocations = order.getId() != null
                ? orderStockAllocationService.getOrderAllocations(order.getId())
                : Collections.emptyList();
        return mapToResponse(order, allocations);
    }

    private OrderResponse mapToResponse(Order order, List<OrderStockRequirementResponseDTO> allocations) {
        List<OrderStockRequirementResponseDTO> safeAllocations = allocations != null ? allocations : Collections.emptyList();
        Map<Long, OrderStockRequirementResponseDTO> allocationByItemId = safeAllocations.stream()
                .filter(a -> a.getOrderItemId() != null && !"REVERSED".equalsIgnoreCase(a.getStatus()))
                .collect(Collectors.toMap(
                        OrderStockRequirementResponseDTO::getOrderItemId,
                        a -> a,
                        (first, second) -> second));

        OrderResponse response = new OrderResponse();
        response.setId(order.getId());
        response.setOrderNumber(order.getOrderNumber());
        response.setAssignedUserId(order.getAssignedUserId());

        // Sales stage fields
        response.setCustomerName(order.getCustomerName());
        response.setPiNumber(order.getPiNumber());
        response.setProductDetails(order.getProductDetails());
        response.setQuantity(order.getTotalQuantity());
        response.setMobileNumber(order.getMobileNumber());
        response.setExpectedDeliveryDate(order.getExpectedDeliveryDate());
        response.setPaymentStatus(order.getPaymentStatus());
        response.setTotalInvoiceAmount(order.getTotalInvoiceAmount());
        response.setReceivedAmount(order.getReceivedAmount());
        response.setPendingAmount(order.getPendingAmount());
        response.setPriority(order.getPriority());

        // Order items (multiple products) with per-item warranty & stock allocation status
        if (order.getOrderItems() != null && !order.getOrderItems().isEmpty()) {
            List<OrderItemResponse> itemResponses = order.getOrderItems().stream()
                    .map(item -> {
                        OrderItemResponse itemResp = new OrderItemResponse();
                        itemResp.setId(item.getId());
                        itemResp.setProductId(item.getProduct() != null ? item.getProduct().getId() : null);
                        itemResp.setProductDetails(item.getProductDetails());
                        itemResp.setQuantity(item.getQuantity());
                        OrderStockRequirementResponseDTO alloc = item.getId() != null
                                ? allocationByItemId.get(item.getId())
                                : null;
                        if (alloc != null) {
                            itemResp.setStockStatus(alloc.getStatus());
                            itemResp.setDeductedQuantity(alloc.getDeductedQuantity());
                            itemResp.setShortageQuantity(alloc.getShortageQuantity());
                            itemResp.setStockMessage(alloc.getMessage());
                        }
                        itemResp.setServiceWarrantyMonths(item.getServiceWarrantyMonths());
                        itemResp.setFullWarrantyMonths(item.getFullWarrantyMonths());
                        itemResp.setTotalWarrantyMonths(item.getTotalWarrantyMonths());
                        itemResp.setWarrantyStartDate(item.getWarrantyStartDate());
                        itemResp.setWarrantyEndDate(item.getWarrantyEndDate());
                        if (item.getBarcodes() != null && !item.getBarcodes().isEmpty()) {
                            itemResp.setBarcodes(Arrays.asList(item.getBarcodes().split(",")));
                        } else {
                            itemResp.setBarcodes(new ArrayList<>());
                        }
                        return itemResp;
                    })
                    .collect(Collectors.toList());
            response.setOrderItems(itemResponses);
        } else {
            // Backward compat: build a single-item list from legacy fields
            if (order.getProductDetails() != null) {
                OrderItemResponse legacyItem = new OrderItemResponse();
                legacyItem.setProductDetails(order.getProductDetails());
                legacyItem.setQuantity(order.getQuantity());
                response.setOrderItems(List.of(legacyItem));
            } else {
                response.setOrderItems(new ArrayList<>());
            }
        }

        // Tracking updates
        if (order.getTrackingUpdates() != null && !order.getTrackingUpdates().isEmpty()) {
            List<OrderTrackingResponseDTO> trackingResponses = order.getTrackingUpdates().stream()
                    .map(track -> {
                        OrderTrackingResponseDTO trackResp = new OrderTrackingResponseDTO();
                        trackResp.setId(track.getId());
                        trackResp.setStatus(track.getStatus());
                        trackResp.setLocation(track.getLocation());
                        trackResp.setDescription(track.getDescription());
                        trackResp.setTrackingTimestamp(track.getTrackingTimestamp());
                        trackResp.setCreatedByAdminEmail(track.getCreatedByAdminEmail());
                        return trackResp;
                    })
                    .collect(Collectors.toList());
            response.setTrackingUpdates(trackingResponses);
        } else {
            response.setTrackingUpdates(new ArrayList<>());
        }

        // Lifecycle status
        response.setOrderStatus(order.getOrderStatus());

        // Stock allocation summary
        response.setStockAllocations(new ArrayList<>(safeAllocations));
        response.setOverallStockStatus(orderStockAllocationService.computeOverallStockStatus(safeAllocations));

        // Production stage
        response.setProductionStatus(order.getProductionStatus());

        // SCM stage
        response.setInvoiceNumber(order.getInvoiceNumber());
        if (order.getBarcode() != null && !order.getBarcode().isEmpty()) {
            response.setBarcodes(Arrays.asList(order.getBarcode().split(",")));
        } else {
            response.setBarcodes(new ArrayList<>());
        }
        response.setServiceWarrantyMonths(order.getServiceWarrantyMonths());
        response.setFullWarrantyMonths(order.getFullWarrantyMonths());
        response.setTotalWarrantyMonths(order.getTotalWarrantyMonths());
        response.setWarrantyStartDate(order.getWarrantyStartDate());
        response.setWarrantyEndDate(order.getWarrantyEndDate());
        response.setTrackingId(order.getTrackingId());

        // Audit fields
        response.setCreatedByAdminEmail(order.getCreatedByAdminEmail());
        response.setProductionUpdatedByEmail(order.getProductionUpdatedByEmail());
        response.setScmUpdatedByEmail(order.getScmUpdatedByEmail());

        // Timestamps
        response.setCreatedAt(order.getCreatedAt());
        response.setUpdatedAt(order.getUpdatedAt());
        response.setProductionCompletedAt(order.getProductionCompletedAt());
        response.setScmCompletedAt(order.getScmCompletedAt());
        response.setDispatchedAt(order.getDispatchedAt());
        response.setDeliveredAt(order.getDeliveredAt());

        return response;
    }
}

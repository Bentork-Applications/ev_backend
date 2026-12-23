package com.bentork.ev_system.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;

import com.bentork.ev_system.dto.request.CreateQuotationDTO;
import com.bentork.ev_system.dto.request.UpdateQuotationDTO;
import com.bentork.ev_system.dto.response.PagedResponse;
import com.bentork.ev_system.dto.response.QuotationResponse;
import com.bentork.ev_system.enums.OpportunityStage;
import com.bentork.ev_system.enums.OrderStatus;
import com.bentork.ev_system.enums.PaymentStatus;
import com.bentork.ev_system.enums.ProductionStatus;
import com.bentork.ev_system.enums.QuotationStatus;
import com.bentork.ev_system.model.Opportunity;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.OrderItem;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.model.Quotation;
import com.bentork.ev_system.model.QuotationItem;
import com.bentork.ev_system.model.SalesCompany;
import com.bentork.ev_system.model.User;
import com.bentork.ev_system.repository.OpportunityRepository;
import com.bentork.ev_system.repository.OrderRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.QuotationRepository;
import com.bentork.ev_system.repository.SalesCompanyRepository;
import com.bentork.ev_system.repository.UserRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class QuotationService {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "createdAt", "updatedAt", "validUntil", "finalAmount", "totalAmount", "quoteNumber", "status");

    private final QuotationRepository quotationRepository;
    private final OpportunityRepository opportunityRepository;
    private final SalesCompanyRepository companyRepository;
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final OrderStockAllocationService orderStockAllocationService;

    @Transactional
    public QuotationResponse createQuotation(CreateQuotationDTO dto, String adminEmail) {
        SalesCompany company = companyRepository.findById(dto.getCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Company not found"));

        Quotation quotation = new Quotation();
        quotation.setQuoteNumber(generateQuoteNumber());
        quotation.setCompany(company);
        quotation.setStatus(QuotationStatus.DRAFT.getValue());
        quotation.setDiscount(dto.getDiscount() != null ? dto.getDiscount() : 0.0);
        quotation.setTermsAndConditions(dto.getTermsAndConditions());
        quotation.setCreatedByAdminEmail(adminEmail);

        if (dto.getValidUntil() != null && !dto.getValidUntil().isEmpty()) {
            quotation.setValidUntil(parseDate(dto.getValidUntil()));
        }
        if (dto.getOpportunityId() != null) {
            Opportunity opp = opportunityRepository.findById(dto.getOpportunityId())
                    .orElseThrow(() -> new IllegalArgumentException("Opportunity not found"));
            quotation.setOpportunity(opp);
        }

        // Build line items and calculate totals
        populateLineItemsAndTotals(quotation, dto.getItems());

        Quotation saved = quotationRepository.save(quotation);
        log.info("Quotation {} created by {}", saved.getQuoteNumber(), adminEmail);
        return mapToResponse(saved);
    }

    /**
     * Update an existing Quotation (allowed in DRAFT or SENT status unless converted to an Order).
     * Rebuilds line items and recalculates totalAmount / finalAmount.
     */
    @Transactional
    public QuotationResponse updateQuotation(Long id, UpdateQuotationDTO dto, String adminEmail) {
        if (dto == null) {
            throw new IllegalArgumentException("Update payload is required");
        }
        Quotation quotation = findById(id);

        if (QuotationStatus.ACCEPTED.matches(quotation.getStatus())
                || QuotationStatus.REJECTED.matches(quotation.getStatus())
                || QuotationStatus.EXPIRED.matches(quotation.getStatus())) {
            throw new IllegalStateException("Cannot edit quotation in '" + quotation.getStatus() + "' status");
        }
        if (orderRepository.findByPiNumber(quotation.getQuoteNumber()).isPresent()) {
            throw new IllegalStateException("Cannot edit quotation " + quotation.getQuoteNumber() + " already converted to an order");
        }

        if (dto.getCompanyId() != null) {
            SalesCompany company = companyRepository.findById(dto.getCompanyId())
                    .orElseThrow(() -> new IllegalArgumentException("Company not found"));
            quotation.setCompany(company);
        }
        if (dto.getOpportunityId() != null) {
            if (dto.getOpportunityId() <= 0) {
                quotation.setOpportunity(null);
            } else {
                Opportunity opp = opportunityRepository.findById(dto.getOpportunityId())
                        .orElseThrow(() -> new IllegalArgumentException("Opportunity not found"));
                quotation.setOpportunity(opp);
            }
        }
        if (dto.getDiscount() != null) {
            quotation.setDiscount(dto.getDiscount());
        }
        if (dto.getTermsAndConditions() != null) {
            quotation.setTermsAndConditions(dto.getTermsAndConditions());
        }
        if (dto.getValidUntil() != null) {
            quotation.setValidUntil(dto.getValidUntil().trim().isEmpty() ? null : parseDate(dto.getValidUntil()));
        }

        if (dto.getItems() != null) {
            if (dto.getItems().isEmpty()) {
                throw new IllegalArgumentException("Quotation must have at least one line item");
            }
            quotation.getItems().clear();
            populateLineItemsAndTotals(quotation, dto.getItems());
        } else {
            double total = quotation.getTotalAmount() != null ? quotation.getTotalAmount() : 0.0;
            double discountAmount = quotation.getDiscount() != null ? quotation.getDiscount() : 0.0;
            quotation.setFinalAmount(Math.max(0.0, total - discountAmount));
        }

        if (QuotationStatus.SENT.matches(quotation.getStatus())) {
            int currentVersion = quotation.getVersion() != null ? quotation.getVersion() : 1;
            quotation.setVersion(currentVersion + 1);
        }

        Quotation saved = quotationRepository.save(quotation);
        log.info("Quotation {} updated by {} (version {})", saved.getQuoteNumber(), adminEmail, saved.getVersion());
        return mapToResponse(saved);
    }

    /**
     * Delete a Quotation unless it is ACCEPTED or already converted to an Order.
     */
    @Transactional
    public void deleteQuotation(Long id, String adminEmail) {
        Quotation quotation = findById(id);

        if (QuotationStatus.ACCEPTED.matches(quotation.getStatus())) {
            throw new IllegalStateException("Cannot delete an ACCEPTED quotation");
        }
        if (orderRepository.findByPiNumber(quotation.getQuoteNumber()).isPresent()) {
            throw new IllegalStateException(
                    "Cannot delete quotation " + quotation.getQuoteNumber() + " because an Order is linked to it");
        }

        quotationRepository.delete(quotation);
        log.info("Quotation {} (ID: {}) deleted by {}", quotation.getQuoteNumber(), id, adminEmail);
    }

    private void populateLineItemsAndTotals(Quotation quotation, List<CreateQuotationDTO.QuotationLineItemDTO> itemDtos) {
        if (itemDtos == null || itemDtos.isEmpty()) {
            throw new IllegalArgumentException("At least one quotation line item is required");
        }
        double totalAmount = 0.0;
        for (CreateQuotationDTO.QuotationLineItemDTO itemDto : itemDtos) {
            if (itemDto.getQuantity() == null || itemDto.getQuantity() <= 0) {
                throw new IllegalArgumentException("Item quantity must be greater than zero");
            }
            if (itemDto.getUnitPrice() == null || itemDto.getUnitPrice() < 0) {
                throw new IllegalArgumentException("Item unit price must be non-negative");
            }
            QuotationItem item = new QuotationItem();
            item.setQuotation(quotation);
            item.setQuantity(itemDto.getQuantity());
            item.setUnitPrice(itemDto.getUnitPrice());
            item.setTotalPrice(itemDto.getQuantity() * itemDto.getUnitPrice());

            if (itemDto.getProductId() != null) {
                Product product = productRepository.findById(itemDto.getProductId())
                        .orElseThrow(() -> new IllegalArgumentException("Product not found: " + itemDto.getProductId()));
                item.setProductId(product.getId());
                item.setProductDescription(
                        itemDto.getProductDescription() != null ? itemDto.getProductDescription() : product.buildSpecString());
            } else {
                item.setProductDescription(itemDto.getProductDescription());
            }

            quotation.getItems().add(item);
            totalAmount += item.getTotalPrice();
        }

        quotation.setTotalAmount(totalAmount);
        double discountAmount = quotation.getDiscount() != null ? quotation.getDiscount() : 0.0;
        quotation.setFinalAmount(Math.max(0.0, totalAmount - discountAmount));
    }

    private LocalDate parseDate(String rawDate) {
        String trimmed = rawDate.trim();
        if (trimmed.length() > 10 && trimmed.charAt(10) == 'T') {
            return LocalDate.parse(trimmed.substring(0, 10));
        }
        return LocalDate.parse(trimmed);
    }

    public QuotationResponse markAsSent(Long quotationId) {
        Quotation quotation = findById(quotationId);
        if (!QuotationStatus.DRAFT.matches(quotation.getStatus())) {
            throw new IllegalArgumentException("Only DRAFT quotations can be sent");
        }
        quotation.setStatus(QuotationStatus.SENT.getValue());
        return mapToResponse(quotationRepository.save(quotation));
    }

    /**
     * Accept a quotation. This also automatically marks the linked Opportunity as WON,
     * completing the sales pipeline progression.
     */
    @Transactional
    public QuotationResponse markAsAccepted(Long quotationId) {
        Quotation quotation = findById(quotationId);
        if (!QuotationStatus.SENT.matches(quotation.getStatus())) {
            throw new IllegalArgumentException("Only SENT quotations can be accepted");
        }
        quotation.setStatus(QuotationStatus.ACCEPTED.getValue());
        Quotation saved = quotationRepository.save(quotation);

        // Auto-mark the linked Opportunity as WON
        if (quotation.getOpportunity() != null) {
            Opportunity opp = quotation.getOpportunity();
            if (!OpportunityStage.WON.matches(opp.getStage()) && !OpportunityStage.LOST.matches(opp.getStage())) {
                opp.setStage(OpportunityStage.WON.getValue());
                opp.setProbability(OpportunityStage.WON.getProbability());
                opportunityRepository.save(opp);
                log.info("Opportunity {} auto-marked as WON (quotation {} accepted)",
                        opp.getOpportunityNumber(), quotation.getQuoteNumber());
            }
        }

        return mapToResponse(saved);
    }

    public QuotationResponse markAsRejected(Long quotationId) {
        Quotation quotation = findById(quotationId);
        if (!QuotationStatus.SENT.matches(quotation.getStatus())) {
            throw new IllegalArgumentException("Only SENT quotations can be rejected");
        }
        quotation.setStatus(QuotationStatus.REJECTED.getValue());
        return mapToResponse(quotationRepository.save(quotation));
    }

    @Transactional(readOnly = true)
    public QuotationResponse getQuotationById(Long id) {
        return mapToResponse(findById(id));
    }

    /**
     * Get ALL quotations across all opportunities and companies.
     */
    @Transactional(readOnly = true)
    public List<QuotationResponse> getAllQuotations() {
        return quotationRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::mapToResponse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public PagedResponse<QuotationResponse> getAllQuotationsPaged(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(safePage, safeSize);
        Page<Quotation> quotePage = quotationRepository.findAllByOrderByCreatedAtDesc(pageable);
        List<QuotationResponse> content = quotePage.getContent().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
        return PagedResponse.of(content, safePage, safeSize, quotePage.getTotalElements(), quotePage.getTotalPages(), quotePage.isLast());
    }

    /**
     * Filter quotations by status, search query, company, and opportunity (flat list).
     */
    @Transactional(readOnly = true)
    public List<QuotationResponse> searchQuotations(
            String status,
            String search,
            Long companyId,
            Long opportunityId,
            String sortBy,
            String sortDir) {
        Specification<Quotation> spec = buildFilterSpecification(status, search, companyId, opportunityId);
        Sort sort = resolveSort(sortBy, sortDir);
        return quotationRepository.findAll(spec, sort).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    /**
     * Filter quotations by status, search query, company, and opportunity (paginated).
     */
    @Transactional(readOnly = true)
    public PagedResponse<QuotationResponse> searchQuotationsPaged(
            String status,
            String search,
            Long companyId,
            Long opportunityId,
            int page,
            int size,
            String sortBy,
            String sortDir) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Specification<Quotation> spec = buildFilterSpecification(status, search, companyId, opportunityId);
        Sort sort = resolveSort(sortBy, sortDir);
        Pageable pageable = PageRequest.of(safePage, safeSize, sort);

        Page<Quotation> quotePage = quotationRepository.findAll(spec, pageable);
        List<QuotationResponse> content = quotePage.getContent().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
        return PagedResponse.of(content, safePage, safeSize, quotePage.getTotalElements(), quotePage.getTotalPages(), quotePage.isLast());
    }

    protected Specification<Quotation> buildFilterSpecification(
            String status,
            String search,
            Long companyId,
            Long opportunityId) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (status != null && !status.trim().isEmpty()) {
                List<String> normalizedStatuses = Arrays.stream(status.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty() && !"all".equalsIgnoreCase(s))
                        .map(s -> {
                            QuotationStatus parsed = QuotationStatus.fromString(s);
                            return parsed != null ? parsed.getValue() : s.toLowerCase();
                        })
                        .distinct()
                        .collect(Collectors.toList());

                if (normalizedStatuses.size() == 1) {
                    predicates.add(cb.equal(cb.lower(root.get("status")), normalizedStatuses.get(0)));
                } else if (normalizedStatuses.size() > 1) {
                    predicates.add(cb.lower(root.get("status")).in(normalizedStatuses));
                }
            }

            if (companyId != null) {
                predicates.add(cb.equal(root.get("company").get("id"), companyId));
            }

            if (opportunityId != null) {
                predicates.add(cb.equal(root.get("opportunity").get("id"), opportunityId));
            }

            if (search != null && !search.trim().isEmpty()) {
                String term = "%" + search.toLowerCase().trim() + "%";
                Join<Quotation, SalesCompany> companyJoin = root.join("company", JoinType.LEFT);
                Join<Quotation, Opportunity> opportunityJoin = root.join("opportunity", JoinType.LEFT);

                List<Predicate> searchPredicates = new ArrayList<>();
                searchPredicates.add(cb.like(cb.lower(root.get("quoteNumber")), term));
                searchPredicates.add(cb.like(cb.lower(companyJoin.get("name")), term));
                searchPredicates.add(cb.like(cb.lower(opportunityJoin.get("title")), term));
                searchPredicates.add(cb.like(cb.lower(opportunityJoin.get("opportunityNumber")), term));
                searchPredicates.add(cb.like(cb.lower(root.get("createdByAdminEmail")), term));
                searchPredicates.add(cb.like(cb.lower(root.get("termsAndConditions")), term));

                if (query != null) {
                    Subquery<Long> itemSubquery = query.subquery(Long.class);
                    Root<QuotationItem> itemRoot = itemSubquery.from(QuotationItem.class);
                    itemSubquery.select(itemRoot.get("id"))
                            .where(
                                    cb.equal(itemRoot.get("quotation"), root),
                                    cb.like(cb.lower(itemRoot.get("productDescription")), term)
                            );
                    searchPredicates.add(cb.exists(itemSubquery));
                }

                predicates.add(cb.or(searchPredicates.toArray(new Predicate[0])));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private Sort resolveSort(String sortBy, String sortDir) {
        String field = (sortBy != null && ALLOWED_SORT_FIELDS.contains(sortBy.trim()))
                ? sortBy.trim()
                : "createdAt";
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir != null ? sortDir.trim() : null)
                ? Sort.Direction.ASC
                : Sort.Direction.DESC;
        return Sort.by(direction, field).and(Sort.by(Sort.Direction.DESC, "id"));
    }

    @Transactional(readOnly = true)
    public List<QuotationResponse> getQuotationsForOpportunity(Long opportunityId) {
        return quotationRepository.findByOpportunityIdOrderByVersionDesc(opportunityId).stream()
                .map(this::mapToResponse).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<QuotationResponse> getQuotationsForCompany(Long companyId) {
        return quotationRepository.findByCompanyIdOrderByCreatedAtDesc(companyId).stream()
                .map(this::mapToResponse).collect(Collectors.toList());
    }

    // ==================== QUOTATION → ORDER CONVERSION ====================

    /**
     * Convert an accepted Quotation into an Order.
     *
     * This bridges the CRM pipeline to the existing Order pipeline:
     * - Maps QuotationItems → OrderItems
     * - Uses the Quotation's company details for customer info
     * - Sets the Opportunity's linkedOrderId
     * - The Order starts in SALES_REGISTERED status
     *
     * @param quotationId the accepted quotation to convert
     * @param adminEmail the sales admin performing the conversion
     * @return the created Order's ID
     */
    @Transactional
    public Long convertToOrder(Long quotationId, String adminEmail) {
        Quotation quotation = findById(quotationId);

        // Validate quotation is accepted
        if (!QuotationStatus.ACCEPTED.matches(quotation.getStatus())) {
            throw new IllegalArgumentException("Only ACCEPTED quotations can be converted to orders. Current status: "
                    + quotation.getStatus());
        }

        SalesCompany company = quotation.getCompany();
        if (company == null) {
            throw new IllegalArgumentException("Quotation has no linked company");
        }

        // Check if the opportunity already has a linked order
        Opportunity opp = quotation.getOpportunity();
        if (opp != null && opp.getLinkedOrderId() != null) {
            throw new IllegalArgumentException("Opportunity " + opp.getOpportunityNumber()
                    + " already has a linked order (ID: " + opp.getLinkedOrderId() + ")");
        }

        // Build the Order
        Order order = new Order();
        order.setOrderNumber(generateOrderNumber());
        order.setCustomerName(company.getName());
        order.setPiNumber(quotation.getQuoteNumber()); // Use quote number as PI reference
        order.setMobileNumber(company.getPhone() != null ? company.getPhone() : "0000000000");
        order.setExpectedDeliveryDate(LocalDate.now().plusDays(30)); // Default 30 days
        order.setTotalInvoiceAmount(quotation.getFinalAmount() != null ? quotation.getFinalAmount() : 0.0);
        order.setReceivedAmount(0.0);
        order.setPendingAmount(order.getTotalInvoiceAmount());
        order.setPriority("medium");
        order.setOrderStatus(OrderStatus.SALES_REGISTERED.getValue());
        order.setProductionStatus(ProductionStatus.CONFIRM.getValue());
        order.setPaymentStatus(PaymentStatus.PENDING.getValue());
        order.setCreatedByAdminEmail(adminEmail);

        // We need an assignedUserId — try to find a user by the company's phone or use a default
        Long assignedUserId = findOrCreateAssignedUserId(company);
        order.setAssignedUserId(assignedUserId);

        if (quotation.getItems() == null || quotation.getItems().isEmpty()) {
            throw new IllegalArgumentException(
                    "Quotation must have at least one line item before converting to an order");
        }

        // Map QuotationItems → OrderItems
        StringBuilder productDetailsSb = new StringBuilder();
        int totalQuantity = 0;
        for (QuotationItem qi : quotation.getItems()) {
            OrderItem orderItem = new OrderItem();
            orderItem.setOrder(order);
            if (qi.getProductId() != null) {
                productRepository.findById(qi.getProductId()).ifPresent(orderItem::setProduct);
            }
            orderItem.setProductDetails(qi.getProductDescription());
            orderItem.setQuantity(qi.getQuantity());
            order.getOrderItems().add(orderItem);

            totalQuantity += qi.getQuantity();
            if (productDetailsSb.length() > 0) {
                productDetailsSb.append(", ");
            }
            productDetailsSb.append(qi.getProductDescription());
        }

        // Legacy fields (cap productDetails safely at column length 255)
        String combinedDetails = productDetailsSb.length() > 0 ? productDetailsSb.toString() : "From Quotation";
        order.setProductDetails(combinedDetails.length() > 255 ? combinedDetails.substring(0, 255) : combinedDetails);
        order.setQuantity(totalQuantity > 0 ? totalQuantity : 1);

        Order savedOrder = orderRepository.save(order);
        orderStockAllocationService.allocateForOrder(savedOrder, adminEmail);

        // Link the opportunity to the order
        if (opp != null) {
            opp.setLinkedOrderId(savedOrder.getId());
            opportunityRepository.save(opp);
        }

        log.info("Quotation {} converted to Order {} by {}",
                quotation.getQuoteNumber(), savedOrder.getOrderNumber(), adminEmail);

        return savedOrder.getId();
    }

    // ==================== HELPERS ====================

    public Quotation findById(Long id) {
        return quotationRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Quotation not found with ID: " + id));
    }

    private String generateQuoteNumber() {
        String datePart = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String randomPart = String.format("%04d", (int) (Math.random() * 10000));
        return "QT-" + datePart + "-" + randomPart;
    }

    private String generateOrderNumber() {
        String datePart = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String randomPart = String.format("%04d", (int) (Math.random() * 10000));
        return "ORD-" + datePart + "-" + randomPart;
    }

    /**
     * Find a user to assign the order to. Tries the company's phone number first,
     * then falls back to user ID 1 only if that user exists; otherwise returns null.
     */
    private Long findOrCreateAssignedUserId(SalesCompany company) {
        if (company.getPhone() != null && !company.getPhone().isEmpty()) {
            return userRepository.findByMobile(company.getPhone())
                    .map(User::getId)
                    .orElseGet(() -> userRepository.findById(1L).map(User::getId).orElse(null));
        }
        return userRepository.findById(1L).map(User::getId).orElse(null);
    }

    public QuotationResponse mapToResponse(Quotation q) {
        QuotationResponse response = new QuotationResponse();
        response.setId(q.getId());
        response.setQuoteNumber(q.getQuoteNumber());
        response.setVersion(q.getVersion());
        response.setStatus(q.getStatus());
        response.setTotalAmount(q.getTotalAmount());
        response.setDiscount(q.getDiscount());
        response.setFinalAmount(q.getFinalAmount());
        response.setValidUntil(q.getValidUntil());
        response.setTermsAndConditions(q.getTermsAndConditions());
        response.setCreatedByAdminEmail(q.getCreatedByAdminEmail());
        response.setCreatedAt(q.getCreatedAt());
        response.setUpdatedAt(q.getUpdatedAt());

        if (q.getCompany() != null) {
            response.setCompanyId(q.getCompany().getId());
            response.setCompanyName(q.getCompany().getName());
        }
        if (q.getOpportunity() != null) {
            response.setOpportunityId(q.getOpportunity().getId());
            response.setOpportunityTitle(q.getOpportunity().getTitle());
        }

        if (q.getItems() != null) {
            List<QuotationResponse.QuotationItemResponse> items = q.getItems().stream()
                    .map(item -> {
                        QuotationResponse.QuotationItemResponse ir = new QuotationResponse.QuotationItemResponse();
                        ir.setId(item.getId());
                        ir.setProductId(item.getProductId());
                        ir.setProductDescription(item.getProductDescription());
                        ir.setQuantity(item.getQuantity());
                        ir.setUnitPrice(item.getUnitPrice());
                        ir.setTotalPrice(item.getTotalPrice());
                        return ir;
                    }).collect(Collectors.toList());
            response.setItems(items);
        } else {
            response.setItems(new ArrayList<>());
        }

        return response;
    }
}

package com.bentork.ev_system.service;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import com.bentork.ev_system.dto.request.CreateQuotationDTO;
import com.bentork.ev_system.dto.request.UpdateQuotationDTO;
import com.bentork.ev_system.dto.response.PagedResponse;
import com.bentork.ev_system.dto.response.QuotationResponse;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.Quotation;
import com.bentork.ev_system.model.QuotationItem;
import com.bentork.ev_system.model.SalesCompany;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import com.bentork.ev_system.repository.OpportunityRepository;
import com.bentork.ev_system.repository.OrderRepository;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.repository.QuotationRepository;
import com.bentork.ev_system.repository.SalesCompanyRepository;
import com.bentork.ev_system.repository.UserRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class QuotationServiceTest {

    @Mock
    private QuotationRepository quotationRepository;
    @Mock
    private OpportunityRepository opportunityRepository;
    @Mock
    private SalesCompanyRepository companyRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private OrderStockAllocationService orderStockAllocationService;

    private QuotationService quotationService;
    private SalesCompany company;

    @BeforeEach
    void setUp() {
        quotationService = new QuotationService(
                quotationRepository,
                opportunityRepository,
                companyRepository,
                productRepository,
                orderRepository,
                userRepository,
                orderStockAllocationService);

        company = new SalesCompany();
        company.setId(4L);
        company.setName("Mahindra Logistics");
    }

    @Test
    @DisplayName("updateQuotation rebuilds line items, recalculates totals, and increments version when SENT")
    void testUpdateQuotation_RecalculatesAndGuardsAccepted() {
        Quotation existing = new Quotation();
        existing.setId(10L);
        existing.setQuoteNumber("QT-2026-0010");
        existing.setCompany(company);
        existing.setStatus("sent");
        existing.setVersion(1);
        existing.setTotalAmount(50000.0);
        existing.setDiscount(0.0);
        existing.setFinalAmount(50000.0);

        QuotationItem oldItem = new QuotationItem();
        oldItem.setQuotation(existing);
        oldItem.setProductDescription("Old Charger");
        oldItem.setQuantity(1);
        oldItem.setUnitPrice(50000.0);
        oldItem.setTotalPrice(50000.0);
        existing.getItems().add(oldItem);

        when(quotationRepository.findById(10L)).thenReturn(Optional.of(existing));
        when(orderRepository.findByPiNumber("QT-2026-0010")).thenReturn(Optional.empty());
        when(quotationRepository.save(any(Quotation.class))).thenAnswer(inv -> inv.getArgument(0));

        CreateQuotationDTO.QuotationLineItemDTO newItem = new CreateQuotationDTO.QuotationLineItemDTO();
        newItem.setProductDescription("60kW DC Fast Charger");
        newItem.setQuantity(2);
        newItem.setUnitPrice(100000.0);

        UpdateQuotationDTO dto = new UpdateQuotationDTO();
        dto.setDiscount(10000.0);
        dto.setValidUntil("2026-12-31");
        dto.setTermsAndConditions("50% advance");
        dto.setItems(List.of(newItem));

        QuotationResponse resp = quotationService.updateQuotation(10L, dto, "sales@bentork.com");
        assertEquals(200000.0, resp.getTotalAmount());
        assertEquals(190000.0, resp.getFinalAmount());
        assertEquals(2, resp.getVersion());
        assertEquals(1, resp.getItems().size());
        assertEquals("60kW DC Fast Charger", resp.getItems().get(0).getProductDescription());

        // Accepted quotations cannot be updated
        existing.setStatus("accepted");
        assertThrows(IllegalStateException.class,
                () -> quotationService.updateQuotation(10L, dto, "sales@bentork.com"));
    }

    @Test
    @DisplayName("deleteQuotation deletes draft/rejected quotes and blocks accepted or order-linked quotes")
    void testDeleteQuotation() {
        Quotation draft = new Quotation();
        draft.setId(11L);
        draft.setQuoteNumber("QT-2026-0011");
        draft.setStatus("draft");

        when(quotationRepository.findById(11L)).thenReturn(Optional.of(draft));
        when(orderRepository.findByPiNumber("QT-2026-0011")).thenReturn(Optional.empty());

        quotationService.deleteQuotation(11L, "admin@bentork.com");
        verify(quotationRepository).delete(draft);

        Quotation accepted = new Quotation();
        accepted.setId(12L);
        accepted.setQuoteNumber("QT-2026-0012");
        accepted.setStatus("accepted");
        when(quotationRepository.findById(12L)).thenReturn(Optional.of(accepted));

        assertThrows(IllegalStateException.class,
                () -> quotationService.deleteQuotation(12L, "admin@bentork.com"));

        Quotation linked = new Quotation();
        linked.setId(13L);
        linked.setQuoteNumber("QT-2026-0013");
        linked.setStatus("sent");
        when(quotationRepository.findById(13L)).thenReturn(Optional.of(linked));
        when(orderRepository.findByPiNumber("QT-2026-0013")).thenReturn(Optional.of(new Order()));

        assertThrows(IllegalStateException.class,
                () -> quotationService.deleteQuotation(13L, "admin@bentork.com"));
    }

    @Test
    @DisplayName("searchQuotations and searchQuotationsPaged apply filtering, sorting, and safe page bounds")
    @SuppressWarnings("unchecked")
    void testSearchQuotations_FlatAndPaged() {
        Quotation sent = new Quotation();
        sent.setId(20L);
        sent.setQuoteNumber("QT-2026-0020");
        sent.setCompany(company);
        sent.setStatus("sent");
        sent.setTotalAmount(100000.0);
        sent.setDiscount(5000.0);
        sent.setFinalAmount(95000.0);

        when(quotationRepository.findAll(any(Specification.class), any(Sort.class)))
                .thenReturn(List.of(sent));

        List<QuotationResponse> flatResults = quotationService.searchQuotations(
                "SENT", "Mahindra", 4L, 9L, "finalAmount", "asc");
        assertEquals(1, flatResults.size());
        assertEquals("QT-2026-0020", flatResults.get(0).getQuoteNumber());

        ArgumentCaptor<Sort> sortCaptor = ArgumentCaptor.forClass(Sort.class);
        verify(quotationRepository).findAll(any(Specification.class), sortCaptor.capture());
        assertEquals(Sort.Direction.ASC, sortCaptor.getValue().getOrderFor("finalAmount").getDirection());

        Page<Quotation> pageResult = new PageImpl<>(List.of(sent));
        when(quotationRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(pageResult);

        PagedResponse<QuotationResponse> pagedResults = quotationService.searchQuotationsPaged(
                "draft,sent", "QT-2026", null, null, -2, 500, "invalidField", "desc");
        assertEquals(0, pagedResults.getPage());
        assertEquals(100, pagedResults.getSize());
        assertEquals(1, pagedResults.getContent().size());

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(quotationRepository).findAll(any(Specification.class), pageableCaptor.capture());
        assertEquals(Sort.Direction.DESC,
                pageableCaptor.getValue().getSort().getOrderFor("createdAt").getDirection());
    }

    @Test
    @DisplayName("buildFilterSpecification constructs multi-status, relation, and line-item search predicates")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void testBuildFilterSpecification_Predicates() {
        Root<Quotation> root = mock(Root.class);
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);

        Path path = mock(Path.class);
        Expression<String> lowerExpr = mock(Expression.class);
        Predicate predicate = mock(Predicate.class);
        Join companyJoin = mock(Join.class);
        Join oppJoin = mock(Join.class);
        Subquery<Long> subquery = mock(Subquery.class);
        Root<QuotationItem> itemRoot = mock(Root.class);

        when(root.get(anyString())).thenReturn(path);
        when(path.get(anyString())).thenReturn(path);
        when(root.join("company", JoinType.LEFT)).thenReturn(companyJoin);
        when(root.join("opportunity", JoinType.LEFT)).thenReturn(oppJoin);
        when(companyJoin.get(anyString())).thenReturn(path);
        when(oppJoin.get(anyString())).thenReturn(path);
        when(query.subquery(Long.class)).thenReturn(subquery);
        when(subquery.from(QuotationItem.class)).thenReturn(itemRoot);
        when(itemRoot.get(anyString())).thenReturn(path);
        when(subquery.select(any())).thenReturn(subquery);
        when(subquery.where(any(Predicate[].class))).thenReturn(subquery);

        when(cb.lower(any())).thenReturn(lowerExpr);
        when(lowerExpr.in(any(Collection.class))).thenReturn(predicate);
        when(cb.equal(any(Expression.class), any(Expression.class))).thenReturn(predicate);
        when(cb.equal(any(Expression.class), any(Object.class))).thenReturn(predicate);
        when(cb.like(any(), anyString())).thenReturn(predicate);
        when(cb.exists(subquery)).thenReturn(predicate);
        when(cb.or(any(Predicate[].class))).thenReturn(predicate);
        when(cb.and(any(Predicate[].class))).thenReturn(predicate);

        Specification<Quotation> spec = quotationService.buildFilterSpecification(
                "DRAFT, sent, all", "60kW", 4L, 9L);
        assertNotNull(spec.toPredicate(root, query, cb));

        verify(lowerExpr).in(List.of("draft", "sent"));
        verify(cb, times(2)).equal(any(Expression.class), any(Object.class));
        verify(cb, times(1)).equal(any(Expression.class), any(Expression.class));
        verify(cb).exists(subquery);
        verify(cb, times(7)).like(lowerExpr, "%60kw%");
    }
}

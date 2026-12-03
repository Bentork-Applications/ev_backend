package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.CreateQuotationDTO;
import com.bentork.ev_system.dto.request.UpdateQuotationDTO;
import com.bentork.ev_system.dto.response.QuotationResponse;
import com.bentork.ev_system.model.Order;
import com.bentork.ev_system.model.Quotation;
import com.bentork.ev_system.model.QuotationItem;
import com.bentork.ev_system.model.SalesCompany;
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
                userRepository);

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
}

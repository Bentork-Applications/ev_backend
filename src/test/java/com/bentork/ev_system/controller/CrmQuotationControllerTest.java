package com.bentork.ev_system.controller;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.bentork.ev_system.dto.request.UpdateQuotationDTO;
import com.bentork.ev_system.dto.response.PagedResponse;
import com.bentork.ev_system.dto.response.QuotationResponse;
import com.bentork.ev_system.service.QuotationService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CrmQuotationControllerTest {

    private MockMvc mockMvc;

    @Mock
    private QuotationService quotationService;

    @BeforeEach
    void setUp() {
        CrmQuotationController controller = new CrmQuotationController(quotationService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("sales@bentork.com", null));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("GET /api/crm/quotations/all should return all quotations")
    void testGetAllQuotations_All() throws Exception {
        QuotationResponse q1 = new QuotationResponse();
        q1.setId(1L);
        q1.setQuoteNumber("QT-001");

        when(quotationService.getAllQuotations()).thenReturn(List.of(q1));

        mockMvc.perform(get("/api/crm/quotations/all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].id").value(1L))
                .andExpect(jsonPath("$[0].quoteNumber").value("QT-001"));
    }

    @Test
    @DisplayName("GET /api/crm/quotations should return all quotations on root path")
    void testGetAllQuotations_Root() throws Exception {
        when(quotationService.getAllQuotations()).thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/crm/quotations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    @DisplayName("GET /api/crm/quotations/all?paged=true should return paginated quotations")
    void testGetAllQuotations_Paged() throws Exception {
        PagedResponse<QuotationResponse> pagedResponse = PagedResponse.of(Collections.emptyList(), 0, 20, 0, 0, true);
        when(quotationService.getAllQuotationsPaged(anyInt(), anyInt())).thenReturn(pagedResponse);

        mockMvc.perform(get("/api/crm/quotations/all").param("paged", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    @DisplayName("GET /api/crm/quotations/{id} should return single quotation")
    void testGetQuotationById() throws Exception {
        QuotationResponse q1 = new QuotationResponse();
        q1.setId(5L);
        q1.setQuoteNumber("QT-005");

        when(quotationService.getQuotationById(5L)).thenReturn(q1);

        mockMvc.perform(get("/api/crm/quotations/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5L))
                .andExpect(jsonPath("$.quoteNumber").value("QT-005"));
    }

    @Test
    @DisplayName("PUT & DELETE /api/crm/quotations/{id} should update and delete quotations")
    void testUpdateAndDeleteQuotation() throws Exception {
        QuotationResponse updated = new QuotationResponse();
        updated.setId(5L);
        updated.setQuoteNumber("QT-005");
        updated.setFinalAmount(95000.0);

        when(quotationService.updateQuotation(eq(5L), any(UpdateQuotationDTO.class), anyString()))
                .thenReturn(updated);

        mockMvc.perform(put("/api/crm/quotations/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"discount\":5000,\"termsAndConditions\":\"Net 30\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5L))
                .andExpect(jsonPath("$.finalAmount").value(95000.0));

        doNothing().when(quotationService).deleteQuotation(eq(5L), anyString());
        mockMvc.perform(delete("/api/crm/quotations/5"))
                .andExpect(status().isOk());

        doThrow(new IllegalStateException("Cannot delete an ACCEPTED quotation"))
                .when(quotationService).deleteQuotation(eq(6L), anyString());
        mockMvc.perform(delete("/api/crm/quotations/6"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("GET /api/crm/quotations supports status and search filtering in flat mode")
    void testFilterQuotations_FlatAndSearchAlias() throws Exception {
        QuotationResponse q1 = new QuotationResponse();
        q1.setId(7L);
        q1.setQuoteNumber("QT-2026-0007");
        q1.setStatus("sent");
        q1.setCompanyName("Mahindra Logistics");

        when(quotationService.searchQuotations(
                eq("sent"), eq("Mahindra"), isNull(), isNull(), eq("createdAt"), eq("desc")))
                .thenReturn(List.of(q1));

        mockMvc.perform(get("/api/crm/quotations")
                        .param("status", "sent")
                        .param("search", "Mahindra"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7L))
                .andExpect(jsonPath("$[0].status").value("sent"));

        when(quotationService.searchQuotations(
                isNull(), eq("QT-2026"), isNull(), isNull(), eq("createdAt"), eq("desc")))
                .thenReturn(List.of(q1));

        mockMvc.perform(get("/api/crm/quotations/search").param("query", "QT-2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].quoteNumber").value("QT-2026-0007"));

        when(quotationService.getAllQuotations()).thenReturn(List.of(q1));
        mockMvc.perform(get("/api/crm/quotations/all")
                        .param("status", "all")
                        .param("search", "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7L));
    }

    @Test
    @DisplayName("GET /api/crm/quotations/all?paged=true supports status, q alias, and sorting")
    void testFilterQuotations_Paged() throws Exception {
        QuotationResponse q2 = new QuotationResponse();
        q2.setId(8L);
        q2.setQuoteNumber("QT-2026-0008");
        q2.setStatus("draft");

        PagedResponse<QuotationResponse> pagedResponse = PagedResponse.of(List.of(q2), 1, 10, 1, 1, true);
        when(quotationService.searchQuotationsPaged(
                eq("draft"), eq("60kW"), eq(4L), eq(9L), eq(1), eq(10), eq("finalAmount"), eq("asc")))
                .thenReturn(pagedResponse);

        mockMvc.perform(get("/api/crm/quotations/all")
                        .param("status", "draft")
                        .param("q", "60kW")
                        .param("companyId", "4")
                        .param("opportunityId", "9")
                        .param("sortBy", "finalAmount")
                        .param("sortDir", "asc")
                        .param("page", "1")
                        .param("size", "10")
                        .param("paged", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(8L))
                .andExpect(jsonPath("$.totalElements").value(1));
    }
}

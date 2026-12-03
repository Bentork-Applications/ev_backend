package com.bentork.ev_system.controller;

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

import com.bentork.ev_system.dto.request.CrmRecordPaymentDTO;
import com.bentork.ev_system.dto.response.CrmPaymentResponse;
import com.bentork.ev_system.exception.GlobalExceptionHandler;
import com.bentork.ev_system.service.CrmOrderService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CrmOrderControllerTest {

    private MockMvc mockMvc;

    @Mock
    private CrmOrderService crmOrderService;

    @BeforeEach
    void setUp() {
        CrmOrderController controller = new CrmOrderController(crmOrderService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("sales@bentork.com", null));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST & GET /api/crm/orders/{id}/payments persist and return paymentMethod, referenceNumber, and notes")
    void testRecordAndGetPayments() throws Exception {
        CrmPaymentResponse resp = new CrmPaymentResponse();
        resp.setPaymentId(11L);
        resp.setOrderId(50L);
        resp.setAmountPaid(25000.0);
        resp.setPaymentMethod("bank_transfer");
        resp.setReferenceNumber("TXN-555");
        resp.setNotes("First installment");

        when(crmOrderService.recordPayment(eq(50L), any(CrmRecordPaymentDTO.class), eq("sales@bentork.com")))
                .thenReturn(resp);
        when(crmOrderService.getPaymentsForOrder(50L)).thenReturn(List.of(resp));

        mockMvc.perform(post("/api/crm/orders/50/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":25000,\"paymentMethod\":\"bank_transfer\",\"referenceNumber\":\"TXN-555\",\"notes\":\"First installment\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(11))
                .andExpect(jsonPath("$.paymentMethod").value("bank_transfer"))
                .andExpect(jsonPath("$.referenceNumber").value("TXN-555"))
                .andExpect(jsonPath("$.notes").value("First installment"));

        // Invalid amount rejected via @Valid
        mockMvc.perform(post("/api/crm/orders/50/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":0,\"paymentMethod\":\"cash\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/crm/orders/50/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].notes").value("First installment"));
    }
}

package com.bentork.ev_system.controller;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.bentork.ev_system.config.JwtAuthenticationEntryPoint;
import com.bentork.ev_system.config.JwtAuthenticationFilter;
import com.bentork.ev_system.config.JwtUtil;
import com.bentork.ev_system.config.OAuth2AuthenticationSuccessHandler;
import com.bentork.ev_system.config.SecurityConfig;
import com.bentork.ev_system.dto.request.CreateOrderDTO;
import com.bentork.ev_system.dto.request.OrderItemDTO;
import com.bentork.ev_system.dto.response.OrderResponse;
import com.bentork.ev_system.exception.GlobalExceptionHandler;
import com.bentork.ev_system.service.CustomUserDetailsService;
import com.bentork.ev_system.service.OrderService;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = OrderController.class,
        properties = {
                "spring.security.oauth2.client.registration.google.client-id=test-client-id",
                "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
                "app.jwt.secret=dGVzdHNlY3JldHRlc3RzZWNyZXR0ZXN0c2VjcmV0dGVzdHNlY3JldHRlc3Q=",
                "rate.limit.enabled=false"
        }
)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        JwtAuthenticationEntryPoint.class,
        GlobalExceptionHandler.class
})
class OrderControllerValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler;

    private CreateOrderDTO buildValidOrderDto() {
        OrderItemDTO item = new OrderItemDTO();
        item.setProductDetails("48V 30Ah LiFePO4 Pack");
        item.setQuantity(2);

        CreateOrderDTO dto = new CreateOrderDTO();
        dto.setCustomerName("Acme Fleet Solutions");
        dto.setAssignedUserId(10L);
        dto.setPiNumber("PI-2026-001");
        dto.setOrderItems(List.of(item));
        dto.setMobileNumber("+91 9876543210");
        dto.setExpectedDeliveryDate("2026-12-30");
        dto.setTotalInvoiceAmount(120000.0);
        dto.setReceivedAmount(30000.0);
        dto.setPriority("high");
        dto.setWarrantyStartDate("2026-12-30");
        dto.setWarrantyEndDate("2028-12-30");
        return dto;
    }

    @Test
    @DisplayName("POST /api/orders/sales/create succeeds for SALES_ADMIN and ADMIN")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testCreateOrder_ValidPayload_SalesAdmin() throws Exception {
        OrderResponse resp = new OrderResponse();
        resp.setId(501L);
        resp.setOrderNumber("ORD-20261209-0501");
        resp.setCustomerName("Acme Fleet Solutions");
        resp.setMobileNumber("9876543210");
        resp.setExpectedDeliveryDate(LocalDate.of(2026, 12, 30));

        when(orderService.createOrder(any(CreateOrderDTO.class), eq("sales@bentork.com"))).thenReturn(resp);

        mockMvc.perform(post("/api/orders/sales/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidOrderDto())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(501))
                .andExpect(jsonPath("$.orderNumber").value("ORD-20261209-0501"));
    }

    @Test
    @DisplayName("POST /api/orders/sales/create allows ADMIN")
    @WithMockUser(username = "admin@bentork.com", authorities = {"ADMIN"})
    void testCreateOrder_ValidPayload_Admin() throws Exception {
        OrderResponse resp = new OrderResponse();
        resp.setId(502L);
        resp.setOrderNumber("ORD-20261209-0502");

        when(orderService.createOrder(any(CreateOrderDTO.class), eq("admin@bentork.com"))).thenReturn(resp);

        mockMvc.perform(post("/api/orders/sales/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidOrderDto())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(502));
    }

    @Test
    @DisplayName("POST /api/orders/sales/create rejects SCM_ADMIN with 403 and unauthenticated with 401")
    @WithMockUser(username = "scm@bentork.com", authorities = {"SCM_ADMIN"})
    void testCreateOrder_ForbiddenForNonSalesRole() throws Exception {
        mockMvc.perform(post("/api/orders/sales/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidOrderDto())))
                .andExpect(status().isForbidden());
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("POST /api/orders/sales/create rejects unauthenticated with 401")
    void testCreateOrder_Unauthorized() throws Exception {
        mockMvc.perform(post("/api/orders/sales/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(buildValidOrderDto())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /api/orders/sales/create enforces Bean Validation on all required fields and nested items")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testCreateOrder_BeanValidationFailures() throws Exception {
        // 1. Empty payload -> all required field errors
        mockMvc.perform(post("/api/orders/sales/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.errors.customerName").exists())
                .andExpect(jsonPath("$.errors.assignedUserId").exists())
                .andExpect(jsonPath("$.errors.piNumber").exists())
                .andExpect(jsonPath("$.errors.orderItems").exists())
                .andExpect(jsonPath("$.errors.mobileNumber").exists())
                .andExpect(jsonPath("$.errors.expectedDeliveryDate").exists())
                .andExpect(jsonPath("$.errors.totalInvoiceAmount").exists())
                .andExpect(jsonPath("$.errors.priority").exists());

        // 2. Invalid mobile, priority, zero invoice, negative received, blank delivery date, quantity 0
        CreateOrderDTO bad = buildValidOrderDto();
        bad.setMobileNumber("12345");
        bad.setPriority("URGENT");
        bad.setTotalInvoiceAmount(0.0);
        bad.setReceivedAmount(-10.0);
        bad.setExpectedDeliveryDate("   ");
        bad.getOrderItems().get(0).setQuantity(0);
        bad.getOrderItems().get(0).setProductDetails(" ");

        mockMvc.perform(post("/api/orders/sales/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(bad)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.errors.mobileNumber").exists())
                .andExpect(jsonPath("$.errors.priority").exists())
                .andExpect(jsonPath("$.errors.totalInvoiceAmount").exists())
                .andExpect(jsonPath("$.errors.receivedAmount").exists())
                .andExpect(jsonPath("$.errors.expectedDeliveryDate").exists())
                .andExpect(jsonPath("$.errors['orderItems[0].quantity']").exists())
                .andExpect(jsonPath("$.errors['orderItems[0].productDetails']").exists());

        // 3. Malformed JSON returns 400
        mockMvc.perform(post("/api/orders/sales/create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignedUserId\":\"not-a-number\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed JSON"));

        verifyNoInteractions(orderService);
    }
}

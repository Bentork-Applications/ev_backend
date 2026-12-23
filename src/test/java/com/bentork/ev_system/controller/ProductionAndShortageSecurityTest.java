package com.bentork.ev_system.controller;

import java.util.List;
import java.util.Optional;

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
import com.bentork.ev_system.dto.request.ProductionMaterialConsumeRequestDTO;
import com.bentork.ev_system.dto.response.OrderStockRequirementResponseDTO;
import com.bentork.ev_system.dto.response.ProductionMaterialConsumeResponseDTO;
import com.bentork.ev_system.exception.GlobalExceptionHandler;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.service.CustomUserDetailsService;
import com.bentork.ev_system.service.InventoryStockService;
import com.bentork.ev_system.service.MaterialInService;
import com.bentork.ev_system.service.MaterialOutService;
import com.bentork.ev_system.service.OrderService;
import com.bentork.ev_system.service.OrderStockAllocationService;
import com.bentork.ev_system.service.ProductService;
import com.bentork.ev_system.service.ProductionMaterialService;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {
                ProductionMaterialController.class,
                OrderStockShortageController.class,
                OrderController.class,
                ProductController.class,
                InventoryController.class,
                InventoryStockController.class,
                MaterialInController.class,
                MaterialOutController.class
        },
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
class ProductionAndShortageSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProductionMaterialService productionMaterialService;
    @MockitoBean
    private OrderStockAllocationService orderStockAllocationService;
    @MockitoBean
    private OrderService orderService;
    @MockitoBean
    private ProductService productService;
    @MockitoBean
    private ProductRepository productRepository;
    @MockitoBean
    private InventoryStockService inventoryStockService;
    @MockitoBean
    private MaterialInService materialInService;
    @MockitoBean
    private MaterialOutService materialOutService;
    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;
    @MockitoBean
    private JwtUtil jwtUtil;
    @MockitoBean
    private OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler;

    @Test
    @DisplayName("PRODUCTION_ADMIN can consume materials and read catalog/barcode lookup, but cannot adjust stock or manage SCM")
    @WithMockUser(username = "prod@bentork.com", authorities = {"PRODUCTION_ADMIN"})
    void testProductionAdminPermissions() throws Exception {
        ProductionMaterialConsumeRequestDTO.Item item = new ProductionMaterialConsumeRequestDTO.Item();
        item.setProductId(15L);
        item.setQuantity(50);
        ProductionMaterialConsumeRequestDTO req = new ProductionMaterialConsumeRequestDTO();
        req.setItems(List.of(item));

        ProductionMaterialConsumeResponseDTO resp = ProductionMaterialConsumeResponseDTO.builder()
                .duplicateRequest(false)
                .items(List.of())
                .build();
        when(productionMaterialService.consumeMaterials(any(), eq("prod@bentork.com"))).thenReturn(resp);
        when(productionMaterialService.getAvailableMaterials(any(), any(), any())).thenReturn(List.of());
        when(productionMaterialService.getUsageHistory(any(), any(), any(), any())).thenReturn(List.of());
        when(productService.getAllActiveProducts()).thenReturn(List.of());

        Product p = new Product();
        p.setId(15L);
        p.setName("Lithium Cells");
        p.setBarcode("CELL-015");
        when(productRepository.findByBarcode("CELL-015")).thenReturn(Optional.of(p));

        mockMvc.perform(get("/api/production/materials/available"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/production/materials/consume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/production/materials/usage"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/products/active"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/inventory/products/lookup").param("code", "CELL-015"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Lithium Cells"));

        // Strictly forbidden SCM / admin-only endpoints
        mockMvc.perform(post("/api/admin/inventory/stock/adjust")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":15,\"quantityDelta\":10,\"reference\":\"test\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/inventory/material-in"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/inventory/material-out"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/inventory/shortages"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/products/admin/all"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("SCM_ADMIN manages shortages, views production usage, and cancels orders, but cannot consume as production")
    @WithMockUser(username = "scm@bentork.com", authorities = {"SCM_ADMIN"})
    void testScmAdminShortageAndUsagePermissions() throws Exception {
        when(orderStockAllocationService.getRequirements(any(), any(), any())).thenReturn(List.of());
        when(orderStockAllocationService.getShortageSummaryByProduct()).thenReturn(List.of());
        when(orderStockAllocationService.fulfillShortage(eq(9L), any(), eq("scm@bentork.com")))
                .thenReturn(OrderStockRequirementResponseDTO.builder().id(9L).status("FULFILLED").build());
        when(productionMaterialService.getUsageHistory(any(), any(), any(), any())).thenReturn(List.of());

        mockMvc.perform(get("/api/admin/inventory/shortages"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/inventory/shortages/summary"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/admin/inventory/shortages/9/fulfill"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FULFILLED"));

        mockMvc.perform(get("/api/production/materials/usage"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/orders/12/cancel"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/production/materials/available"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/production/materials/consume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productId\":15,\"quantity\":5}]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("SALES_ADMIN can view per-order stock allocations and cancel, but cannot fulfill shortages or consume materials")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testSalesAdminBoundaries() throws Exception {
        when(orderStockAllocationService.getOrderAllocations(12L)).thenReturn(List.of());

        mockMvc.perform(get("/api/admin/inventory/shortages/order/12"))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/orders/12/cancel"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/inventory/shortages"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/admin/inventory/shortages/9/fulfill"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/production/materials/consume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productId\":15,\"quantity\":5}]}"))
                .andExpect(status().isForbidden());
    }
}

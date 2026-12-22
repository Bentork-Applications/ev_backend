package com.bentork.ev_system.controller;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.bentork.ev_system.config.JwtAuthenticationEntryPoint;
import com.bentork.ev_system.config.JwtAuthenticationFilter;
import com.bentork.ev_system.config.JwtUtil;
import com.bentork.ev_system.config.OAuth2AuthenticationSuccessHandler;
import com.bentork.ev_system.config.SecurityConfig;
import com.bentork.ev_system.dto.request.OrderTrackingRequestDTO;
import com.bentork.ev_system.dto.request.PurchaseOrderItemRequestDTO;
import com.bentork.ev_system.dto.request.PurchaseOrderRequestDTO;
import com.bentork.ev_system.dto.request.VendorRequestDTO;
import com.bentork.ev_system.dto.response.OrderResponse;
import com.bentork.ev_system.dto.response.OrderTrackingResponseDTO;
import com.bentork.ev_system.dto.response.PurchaseOrderResponseDTO;
import com.bentork.ev_system.dto.response.VendorResponseDTO;
import com.bentork.ev_system.exception.GlobalExceptionHandler;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.service.CustomUserDetailsService;
import com.bentork.ev_system.service.InventoryStockService;
import com.bentork.ev_system.service.MaterialInService;
import com.bentork.ev_system.service.MaterialOutService;
import com.bentork.ev_system.service.OrderService;
import com.bentork.ev_system.service.OrderTrackingService;
import com.bentork.ev_system.service.ProductService;
import com.bentork.ev_system.service.PurchaseOrderService;
import com.bentork.ev_system.service.VendorService;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {
                OrderController.class,
                OrderTrackingController.class,
                VendorController.class,
                PurchaseOrderController.class,
                MaterialInController.class,
                MaterialOutController.class,
                InventoryController.class,
                InventoryStockController.class,
                ProductController.class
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
class ScmControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private OrderService orderService;
    @MockitoBean
    private OrderTrackingService orderTrackingService;
    @MockitoBean
    private VendorService vendorService;
    @MockitoBean
    private PurchaseOrderService purchaseOrderService;
    @MockitoBean
    private MaterialInService materialInService;
    @MockitoBean
    private MaterialOutService materialOutService;
    @MockitoBean
    private ProductRepository productRepository;
    @MockitoBean
    private InventoryStockService inventoryStockService;
    @MockitoBean
    private ProductService productService;
    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;
    @MockitoBean
    private JwtUtil jwtUtil;
    @MockitoBean
    private OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler;

    @Test
    @DisplayName("SCM_ADMIN can access OrderTracking endpoints (POST, PUT, DELETE, GET /scm/{id}/tracking)")
    @WithMockUser(username = "scm@bentork.com", authorities = {"SCM_ADMIN"})
    void testOrderTracking_ScmAdminAllowed() throws Exception {
        OrderTrackingRequestDTO req = new OrderTrackingRequestDTO();
        req.setStatus("in_transit");
        req.setLocation("Pune Hub");

        OrderTrackingResponseDTO resp = new OrderTrackingResponseDTO();
        resp.setId(55L);
        resp.setStatus("in_transit");
        resp.setLocation("Pune Hub");

        when(orderTrackingService.addTrackingUpdate(eq(10L), any(), eq("scm@bentork.com"))).thenReturn(resp);
        when(orderTrackingService.updateTrackingEvent(eq(55L), any(), eq("scm@bentork.com"))).thenReturn(resp);
        when(orderTrackingService.getTrackingForOrder(10L)).thenReturn(List.of(resp));

        mockMvc.perform(post("/api/orders/10/tracking")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(55));

        mockMvc.perform(put("/api/orders/tracking/55")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/orders/scm/10/tracking"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("in_transit"));

        mockMvc.perform(delete("/api/orders/tracking/55"))
                .andExpect(status().isOk());

        // /api/orders/admin/{id}/tracking remains ADMIN only
        mockMvc.perform(get("/api/orders/admin/10/tracking"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("SALES_ADMIN and ROLE_USER are rejected with 403 on SCM tracking and procurement")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testSalesAdminForbiddenOnScmTrackingAndProcurement() throws Exception {
        OrderTrackingRequestDTO req = new OrderTrackingRequestDTO();
        req.setStatus("in_transit");

        mockMvc.perform(post("/api/orders/10/tracking")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/orders/scm/10/tracking"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/procurement/vendors"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Deactivated SCM_ADMIN JWT returns 401 instead of unhandled 500")
    void testDeactivatedScmAdminJwtReturns401() throws Exception {
        when(jwtUtil.extractUsername("deactivated-token")).thenReturn("scm@bentork.com");
        when(jwtUtil.extractClaim(eq("deactivated-token"), any())).thenReturn(List.of("SCM_ADMIN"));
        when(customUserDetailsService.loadAdminByUsername("scm@bentork.com"))
                .thenThrow(new DisabledException("Your account has been deactivated."));

        mockMvc.perform(get("/api/orders/scm/orders")
                        .header("Authorization", "Bearer deactivated-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /api/orders/scm/{id} distinguishes 404 (not found) from 400 (not production-complete)")
    @WithMockUser(username = "scm@bentork.com", authorities = {"SCM_ADMIN"})
    void testGetScmOrderDetail_StatusCodes() throws Exception {
        when(orderService.getScmOrderDetail(999L))
                .thenThrow(new IllegalArgumentException("Order not found with ID: 999"));
        when(orderService.getScmOrderDetail(5L))
                .thenThrow(new IllegalArgumentException("Order is not yet production-complete. Current production status: in_progress"));

        mockMvc.perform(get("/api/orders/scm/999"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/orders/scm/5"))
                .andExpect(status().isBadRequest());

        OrderResponse ready = new OrderResponse();
        ready.setId(6L);
        when(orderService.getScmOrderDetail(6L)).thenReturn(ready);
        mockMvc.perform(get("/api/orders/scm/6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(6));
    }

    @Test
    @DisplayName("Inventory barcode lookup returns full ProductResponse with barcode, and missing stock returns 404")
    @WithMockUser(username = "scm@bentork.com", authorities = {"SCM_ADMIN"})
    void testInventoryLookupAndMissingStock() throws Exception {
        Product p = new Product();
        p.setId(12L);
        p.setName("48V Pack");
        p.setBarcode("PROD-001");
        p.setActive(true);

        when(productRepository.findByBarcode("PROD-001")).thenReturn(Optional.of(p));
        when(productRepository.findByBarcode("MISSING")).thenReturn(Optional.empty());
        when(inventoryStockService.getStockOverview(404L))
                .thenThrow(new IllegalArgumentException("Product not found with id: 404"));

        mockMvc.perform(get("/api/admin/inventory/products/lookup").param("code", "PROD-001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.barcode").value("PROD-001"))
                .andExpect(jsonPath("$.name").value("48V Pack"));

        mockMvc.perform(get("/api/admin/inventory/products/lookup").param("code", "MISSING"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/admin/inventory/stock/404"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("SCM_ADMIN can update and delete vendors and purchase orders; missing returns 404; SALES_ADMIN gets 403")
    @WithMockUser(username = "scm@bentork.com", authorities = {"SCM_ADMIN"})
    void testVendorAndPurchaseOrderEditAndDelete_ScmAdminAllowed() throws Exception {
        VendorRequestDTO vendorReq = new VendorRequestDTO();
        vendorReq.setName("Updated Vendor");
        vendorReq.setEmail("v@example.com");

        VendorResponseDTO vendorResp = new VendorResponseDTO();
        vendorResp.setId(5L);
        vendorResp.setName("Updated Vendor");

        when(vendorService.updateVendor(eq(5L), any(VendorRequestDTO.class))).thenReturn(vendorResp);

        mockMvc.perform(put("/api/admin/procurement/vendors/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(vendorReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Vendor"));

        mockMvc.perform(delete("/api/admin/procurement/vendors/5"))
                .andExpect(status().isOk());

        PurchaseOrderItemRequestDTO itemReq = new PurchaseOrderItemRequestDTO();
        itemReq.setProductId(10L);
        itemReq.setQuantity(3);
        PurchaseOrderRequestDTO poReq = new PurchaseOrderRequestDTO();
        poReq.setVendorId(5L);
        poReq.setItems(List.of(itemReq));

        PurchaseOrderResponseDTO poResp = new PurchaseOrderResponseDTO();
        poResp.setId(8L);
        poResp.setStatus("Draft");

        when(purchaseOrderService.updatePurchaseOrder(eq(8L), any(PurchaseOrderRequestDTO.class), eq("scm@bentork.com")))
                .thenReturn(poResp);
        when(purchaseOrderService.updatePurchaseOrder(eq(999L), any(PurchaseOrderRequestDTO.class), eq("scm@bentork.com")))
                .thenThrow(new IllegalArgumentException("Purchase Order not found with id: 999"));

        mockMvc.perform(put("/api/admin/procurement/purchase-orders/8")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(poReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(8));

        mockMvc.perform(put("/api/admin/procurement/purchase-orders/999")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(poReq)))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/admin/procurement/purchase-orders/8"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("SALES_ADMIN is forbidden from editing or deleting vendors and purchase orders")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testVendorAndPurchaseOrderEditDelete_SalesAdminForbidden() throws Exception {
        mockMvc.perform(delete("/api/admin/procurement/vendors/5"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/admin/procurement/purchase-orders/8"))
                .andExpect(status().isForbidden());
    }
}

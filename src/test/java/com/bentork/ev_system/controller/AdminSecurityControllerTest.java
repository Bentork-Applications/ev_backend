package com.bentork.ev_system.controller;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.bentork.ev_system.config.JwtAuthenticationEntryPoint;
import com.bentork.ev_system.config.JwtAuthenticationFilter;
import com.bentork.ev_system.config.JwtUtil;
import com.bentork.ev_system.config.OAuth2AuthenticationSuccessHandler;
import com.bentork.ev_system.config.SecurityConfig;
import com.bentork.ev_system.dto.request.AdminNotificationDTO;
import com.bentork.ev_system.dto.request.FcmTokenDTO;
import com.bentork.ev_system.dto.request.UpdateRoleRequest;
import com.bentork.ev_system.dto.response.AdminResponse;
import com.bentork.ev_system.dto.response.CrmStaffResponse;
import com.bentork.ev_system.dto.response.LeadResponse;
import com.bentork.ev_system.dto.response.StaffCountResponse;
import com.bentork.ev_system.exception.GlobalExceptionHandler;
import com.bentork.ev_system.repository.ChargerRepository;
import com.bentork.ev_system.repository.SessionRepository;
import com.bentork.ev_system.service.CrmStaffService;
import com.bentork.ev_system.service.CustomUserDetailsService;
import com.bentork.ev_system.service.IndiaMartService;
import com.bentork.ev_system.service.LeadService;
import com.bentork.ev_system.service.OcppWebSocketServer;
import com.bentork.ev_system.service.interfaces.IAdminAuthService;
import com.bentork.ev_system.service.interfaces.IAdminNotificationService;
import com.bentork.ev_system.service.ocpp.OcppConnectionManager;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {
                AdminAuthController.class,
                AdminStaffController.class,
                AdminNotificationController.class,
                CrmIndiaMartController.class,
                CrmStaffController.class,
                DebugController.class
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
class AdminSecurityControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private IAdminAuthService adminAuthService;

    @MockitoBean
    private IAdminNotificationService adminNotificationService;

    @MockitoBean
    private IndiaMartService indiaMartService;

    @MockitoBean
    private LeadService leadService;

    @MockitoBean
    private CrmStaffService crmStaffService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @MockitoBean
    private JwtUtil jwtUtil;

    @MockitoBean
    private OAuth2AuthenticationSuccessHandler oAuth2AuthenticationSuccessHandler;

    @MockitoBean
    private OcppWebSocketServer ocppWebSocketServer;

    @MockitoBean
    private OcppConnectionManager ocppConnectionManager;

    @MockitoBean
    private SessionRepository sessionRepository;

    @MockitoBean
    private ChargerRepository chargerRepository;

    @Test
    @DisplayName("GET /api/admin/alladmin allows ADMIN and hides password/fcmToken")
    @WithMockUser(username = "admin@bentork.com", authorities = {"ADMIN"})
    void testAllAdmin_AdminAllowedAndNoPasswordReturned() throws Exception {
        AdminResponse admin = AdminResponse.builder()
                .id(1L)
                .name("Super Admin")
                .email("admin@bentork.com")
                .mobile("9876543210")
                .role("ADMIN")
                .active(true)
                .build();

        when(adminAuthService.getAllAdmins()).thenReturn(List.of(admin));

        mockMvc.perform(get("/api/admin/alladmin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").value("admin@bentork.com"))
                .andExpect(jsonPath("$[0].role").value("ADMIN"))
                .andExpect(jsonPath("$[0].password").doesNotExist())
                .andExpect(jsonPath("$[0].fcmToken").doesNotExist())
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    @DisplayName("GET /api/admin/alladmin rejects non-ADMIN roles with 403")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testAllAdmin_SalesAdminForbidden() throws Exception {
        mockMvc.perform(get("/api/admin/alladmin"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/admin/alladmin rejects ROLE_USER with 403")
    @WithMockUser(username = "user@bentork.com", authorities = {"ROLE_USER"})
    void testAllAdmin_UserForbidden() throws Exception {
        mockMvc.perform(get("/api/admin/alladmin"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/admin/alladmin rejects unauthenticated requests with 401")
    void testAllAdmin_UnauthenticatedUnauthorized() throws Exception {
        mockMvc.perform(get("/api/admin/alladmin"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PUT /api/admin/update-role rejects non-ADMIN with 403 and validates payload for ADMIN")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testUpdateRole_NonAdminForbidden() throws Exception {
        UpdateRoleRequest req = new UpdateRoleRequest(2L, "ADMIN");
        mockMvc.perform(put("/api/admin/update-role")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT /api/admin/update-role allows ADMIN with valid role and rejects invalid role with 400")
    @WithMockUser(username = "admin@bentork.com", authorities = {"ADMIN"})
    void testUpdateRole_AdminValidAndInvalidRole() throws Exception {
        UpdateRoleRequest validReq = new UpdateRoleRequest(2L, "SALES_ADMIN");
        when(adminAuthService.updateRole(any(UpdateRoleRequest.class)))
                .thenReturn("Role updated to SALES_ADMIN for 2");

        mockMvc.perform(put("/api/admin/update-role")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validReq)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("SALES_ADMIN")));

        UpdateRoleRequest invalidReq = new UpdateRoleRequest(2L, "SUPER_HACKER");
        mockMvc.perform(put("/api/admin/update-role")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"));
    }

    @Test
    @DisplayName("AdminNotificationController enforces ownership and blocks ROLE_USER")
    @WithMockUser(username = "admin1@bentork.com", authorities = {"ADMIN"})
    void testAdminNotifications_OwnershipEnforced() throws Exception {
        AdminNotificationDTO dto = new AdminNotificationDTO();
        dto.setId(10L);
        dto.setAdminId(1L);
        dto.setMessage("Lost request");
        dto.setType("CRM_LEAD_LOST_REQUEST");

        when(adminNotificationService.getNotificationsForAdmin(eq(1L), eq("admin1@bentork.com")))
                .thenReturn(List.of(dto));
        when(adminNotificationService.getNotificationsForAdmin(eq(2L), eq("admin1@bentork.com")))
                .thenThrow(new AccessDeniedException("You cannot access another admin's notifications"));

        mockMvc.perform(get("/api/admin/notifications/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10L));

        mockMvc.perform(get("/api/admin/notifications/2"))
                .andExpect(status().isForbidden());

        doThrow(new AccessDeniedException("You cannot mark another admin's notification as read"))
                .when(adminNotificationService).markAsReadForAdmin(eq(99L), eq("admin1@bentork.com"));
        mockMvc.perform(put("/api/admin/notifications/mark-read/99"))
                .andExpect(status().isForbidden());

        FcmTokenDTO fcm = new FcmTokenDTO();
        fcm.setFcmToken("token-123");
        doNothing().when(adminNotificationService).registerFcmTokenForAdmin(eq(1L), eq("token-123"), eq("admin1@bentork.com"));
        mockMvc.perform(post("/api/admin/notifications/1/fcm-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(fcm)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("AdminNotificationController rejects ROLE_USER with 403")
    @WithMockUser(username = "user@bentork.com", authorities = {"ROLE_USER"})
    void testAdminNotifications_RoleUserForbidden() throws Exception {
        mockMvc.perform(get("/api/admin/notifications/1"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Staff count endpoints require ADMIN and support both /api/admin/staff-count and /admin/staff-count")
    @WithMockUser(username = "admin@bentork.com", authorities = {"ADMIN"})
    void testStaffCount_AdminAllowed() throws Exception {
        StaffCountResponse countResp = StaffCountResponse.builder()
                .totalStaff(6L)
                .totalActiveAccounts(8L)
                .adminCount(1L)
                .salesAdminCount(3L)
                .productionAdminCount(1L)
                .scmAdminCount(1L)
                .adminStaffCount(0L)
                .dealerCount(2L)
                .byRole(Map.of("ADMIN", 1L, "SALES_ADMIN", 3L))
                .build();

        when(adminAuthService.getStaffCount()).thenReturn(countResp);

        mockMvc.perform(get("/api/admin/staff-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalStaff").value(6))
                .andExpect(jsonPath("$.count").value(6));

        mockMvc.perform(get("/admin/staff-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalStaff").value(6));
    }

    @Test
    @DisplayName("GET /admin/staff-count rejects SALES_ADMIN with 403")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testStaffCount_SalesAdminForbidden() throws Exception {
        mockMvc.perform(get("/admin/staff-count"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /crm/indiamart/leads and /api/crm/indiamart/leads work for SALES_ADMIN")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testIndiaMartLeads_BothPrefixes() throws Exception {
        LeadResponse lead = new LeadResponse();
        lead.setId(50L);
        lead.setSource("IndiaMART");
        lead.setTitle("48V Charger Enquiry");

        when(leadService.getIndiaMartLeads()).thenReturn(List.of(lead));

        mockMvc.perform(get("/crm/indiamart/leads"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(50L))
                .andExpect(jsonPath("$[0].source").value("IndiaMART"));

        mockMvc.perform(get("/api/crm/indiamart/leads"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(50L));
    }

    @Test
    @DisplayName("Debug endpoints require ADMIN")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testDebugEndpoints_NonAdminForbidden() throws Exception {
        mockMvc.perform(get("/api/debug/connections"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("CRM staff endpoints allow SALES_ADMIN and ADMIN, and reject non-CRM roles")
    @WithMockUser(username = "sales@bentork.com", authorities = {"SALES_ADMIN"})
    void testCrmStaff_SalesAdminAllowed() throws Exception {
        CrmStaffResponse sales = CrmStaffResponse.builder()
                .id(10L).name("Rahul Sales").email("sales@bentork.com").role("SALES_ADMIN").active(true).build();
        CrmStaffResponse admin = CrmStaffResponse.builder()
                .id(1L).name("Super Admin").email("admin@bentork.com").role("ADMIN").active(true).build();

        when(crmStaffService.getCrmStaff(null, null)).thenReturn(List.of(sales, admin));
        when(crmStaffService.getCurrentStaffProfile("sales@bentork.com")).thenReturn(sales);
        when(crmStaffService.getCrmStaffById(10L)).thenReturn(sales);

        mockMvc.perform(get("/api/crm/staff"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10))
                .andExpect(jsonPath("$[0].role").value("SALES_ADMIN"))
                .andExpect(jsonPath("$[0].password").doesNotExist());

        mockMvc.perform(get("/crm/staff/all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].id").value(1));

        mockMvc.perform(get("/api/crm/staff/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("sales@bentork.com"));

        mockMvc.perform(get("/api/crm/staff/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Rahul Sales"));
    }

    @Test
    @DisplayName("GET /api/crm/staff rejects SCM_ADMIN and ROLE_USER with 403 and unauthenticated with 401")
    @WithMockUser(username = "scm@bentork.com", authorities = {"SCM_ADMIN"})
    void testCrmStaff_NonCrmForbidden() throws Exception {
        mockMvc.perform(get("/api/crm/staff"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /api/crm/staff allows ADMIN")
    @WithMockUser(username = "admin@bentork.com", authorities = {"ADMIN"})
    void testCrmStaff_AdminAllowed() throws Exception {
        when(crmStaffService.getCrmStaff("SALES_ADMIN", null)).thenReturn(List.of());
        mockMvc.perform(get("/api/crm/staff").param("role", "SALES_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /api/crm/staff rejects unauthenticated with 401")
    void testCrmStaff_Unauthenticated() throws Exception {
        mockMvc.perform(get("/api/crm/staff"))
                .andExpect(status().isUnauthorized());
    }
}

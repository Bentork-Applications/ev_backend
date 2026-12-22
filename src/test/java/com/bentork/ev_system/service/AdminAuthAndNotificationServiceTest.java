package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.bentork.ev_system.config.JwtUtil;
import com.bentork.ev_system.dto.request.AdminNotificationDTO;
import com.bentork.ev_system.dto.request.AdminSignupRequest;
import com.bentork.ev_system.dto.request.UpdateRoleRequest;
import com.bentork.ev_system.dto.response.AdminResponse;
import com.bentork.ev_system.dto.response.StaffCountResponse;
import com.bentork.ev_system.model.Admin;
import com.bentork.ev_system.model.AdminNotification;
import com.bentork.ev_system.model.User;
import com.bentork.ev_system.repository.AdminNotificationRepository;
import com.bentork.ev_system.repository.AdminRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityNotFoundException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminAuthAndNotificationServiceTest {

    @Mock
    private AdminRepository adminRepository;
    @Mock
    private AdminNotificationRepository notificationRepository;
    @Mock
    private PushNotificationService pushService;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authManager;
    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private OtpService otpService;
    @Mock
    private OtpDeliveryService otpDeliveryService;

    private AdminAuthService adminAuthService;
    private AdminNotificationService adminNotificationService;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private Admin admin1;
    private Admin admin2;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        adminAuthService = new AdminAuthService(
                adminRepository, passwordEncoder, authManager, jwtUtil, otpService, otpDeliveryService);
        adminNotificationService = new AdminNotificationService(
                notificationRepository, adminRepository, pushService);

        admin1 = new Admin();
        admin1.setId(1L);
        admin1.setName("Super Admin");
        admin1.setEmail("admin1@bentork.com");
        admin1.setMobile("9876543210");
        admin1.setPassword("$2a$10$secretHash");
        admin1.setFcmToken("secret-fcm-token");
        admin1.setRole("ADMIN");
        admin1.setActive(true);

        admin2 = new Admin();
        admin2.setId(2L);
        admin2.setName("Sales Exec");
        admin2.setEmail("sales@bentork.com");
        admin2.setMobile("9988776655");
        admin2.setPassword("$2a$10$otherHash");
        admin2.setRole("SALES_ADMIN");
        admin2.setActive(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("getAllAdmins maps to AdminResponse without password or fcmToken")
    void testGetAllAdmins_ExcludesSecrets() throws Exception {
        when(adminRepository.findByActiveTrue()).thenReturn(List.of(admin1, admin2));

        List<AdminResponse> responses = adminAuthService.getAllAdmins();
        assertEquals(2, responses.size());
        assertEquals("admin1@bentork.com", responses.get(0).getEmail());

        String json = objectMapper.writeValueAsString(responses);
        assertFalse(json.contains("secretHash"));
        assertFalse(json.contains("secret-fcm-token"));
        assertFalse(json.contains("password"));

        // Direct entity serialization is also protected by @JsonIgnore
        String entityJson = objectMapper.writeValueAsString(admin1);
        assertFalse(entityJson.contains("secretHash"));
        assertFalse(entityJson.contains("secret-fcm-token"));

        User user = new User();
        user.setEmail("u@bentork.com");
        user.setPassword("$2a$10$userSecret");
        user.setFcmToken("user-fcm-secret");
        String userJson = objectMapper.writeValueAsString(user);
        assertFalse(userJson.contains("userSecret"));
        assertFalse(userJson.contains("user-fcm-secret"));
    }

    @Test
    @DisplayName("updateRole rejects invalid role, self-demotion, and updates valid role")
    void testUpdateRole() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin1@bentork.com", null));
        when(adminRepository.findById(1L)).thenReturn(Optional.of(admin1));
        when(adminRepository.findById(2L)).thenReturn(Optional.of(admin2));
        when(adminRepository.save(any(Admin.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThrows(IllegalArgumentException.class,
                () -> adminAuthService.updateRole(new UpdateRoleRequest(2L, "INVALID_ROLE")));

        assertThrows(IllegalArgumentException.class,
                () -> adminAuthService.updateRole(new UpdateRoleRequest(1L, "SALES_ADMIN")));

        String result = adminAuthService.updateRole(new UpdateRoleRequest(2L, "SCM_ADMIN"));
        assertTrue(result.contains("SCM_ADMIN"));
        assertEquals("SCM_ADMIN", admin2.getRole());
    }

    @Test
    @DisplayName("getStaffCount aggregates active staff roles")
    void testGetStaffCount() {
        when(adminRepository.countAdminByRoleAndActiveTrue("ADMIN")).thenReturn(1L);
        when(adminRepository.countAdminByRoleAndActiveTrue("ADMIN_STAFF")).thenReturn(2L);
        when(adminRepository.countAdminByRoleAndActiveTrue("SALES_ADMIN")).thenReturn(4L);
        when(adminRepository.countAdminByRoleAndActiveTrue("PRODUCTION_ADMIN")).thenReturn(2L);
        when(adminRepository.countAdminByRoleAndActiveTrue("SCM_ADMIN")).thenReturn(1L);
        when(adminRepository.countAdminByRoleAndActiveTrue("DEALER")).thenReturn(5L);

        StaffCountResponse resp = adminAuthService.getStaffCount();
        assertEquals(10L, resp.getTotalStaff());
        assertEquals(15L, resp.getTotalActiveAccounts());
        assertEquals(4L, resp.getSalesAdminCount());
        assertEquals(10L, resp.getCount());
    }

    @Test
    @DisplayName("AdminNotificationService prevents accessing or modifying another admin's notifications")
    void testNotificationOwnership() {
        AdminNotification n1 = new AdminNotification();
        n1.setId(100L);
        n1.setAdmin(admin1);
        n1.setMessage("Test");
        n1.setType("SYSTEM");
        n1.setRead(false);

        when(adminRepository.findByEmail("admin1@bentork.com")).thenReturn(Optional.of(admin1));
        when(notificationRepository.findByAdminId(1L)).thenReturn(List.of(n1));
        when(notificationRepository.findById(100L)).thenReturn(Optional.of(n1));
        when(notificationRepository.findById(999L)).thenReturn(Optional.empty());

        // Own notifications succeed
        List<AdminNotificationDTO> own = adminNotificationService.getNotificationsForAdmin(1L, "admin1@bentork.com");
        assertEquals(1, own.size());

        // Another admin's notifications fail with AccessDeniedException
        assertThrows(AccessDeniedException.class,
                () -> adminNotificationService.getNotificationsForAdmin(2L, "admin1@bentork.com"));

        // Mark own notification read succeeds
        adminNotificationService.markAsReadForAdmin(100L, "admin1@bentork.com");
        assertTrue(n1.isRead());

        // Mark another admin's notification read fails with AccessDeniedException
        AdminNotification otherNotif = new AdminNotification();
        otherNotif.setId(200L);
        otherNotif.setAdmin(admin2);
        when(notificationRepository.findById(200L)).thenReturn(Optional.of(otherNotif));
        assertThrows(AccessDeniedException.class,
                () -> adminNotificationService.markAsReadForAdmin(200L, "admin1@bentork.com"));

        // Non-existent notification throws EntityNotFoundException
        assertThrows(EntityNotFoundException.class,
                () -> adminNotificationService.markAsReadForAdmin(999L, "admin1@bentork.com"));

        // Register FCM token for another admin fails
        assertThrows(AccessDeniedException.class,
                () -> adminNotificationService.registerFcmTokenForAdmin(2L, "fcm-xyz", "admin1@bentork.com"));
    }

    @Test
    @DisplayName("register persists mobile number and getAllAdmins(true) includes inactive admins")
    void testRegisterPersistsMobileAndIncludeInactive() {
        AdminSignupRequest req = new AdminSignupRequest();
        req.setName("New SCM");
        req.setEmail("newscm@bentork.com");
        req.setMobile("9123456789");
        req.setPassword("secret123");
        req.setConfirmPassword("secret123");

        when(adminRepository.existsByEmail("newscm@bentork.com")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("$2a$hash");
        when(adminRepository.save(any(Admin.class))).thenAnswer(inv -> {
            Admin saved = inv.getArgument(0);
            assertEquals("9123456789", saved.getMobile());
            return saved;
        });

        assertEquals("Admin registered successfully", adminAuthService.register(req));

        Admin inactive = new Admin();
        inactive.setId(3L);
        inactive.setEmail("inactive@bentork.com");
        inactive.setActive(false);
        when(adminRepository.findAll()).thenReturn(List.of(admin1, inactive));

        List<AdminResponse> all = adminAuthService.getAllAdmins(true);
        assertEquals(2, all.size());
    }

    @Test
    @DisplayName("notifyNewUserRegistration and createSystemNotification target only active admins")
    void testSystemNotificationsSkipInactiveAdmins() {
        when(adminRepository.findByActiveTrue()).thenReturn(List.of(admin1));

        adminNotificationService.notifyNewUserRegistration("Ravi");
        adminNotificationService.createSystemNotification("Maintenance", "INFO");

        verify(adminRepository, never()).findAll();
        verify(notificationRepository, times(2)).save(any(AdminNotification.class));
    }
}

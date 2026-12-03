package com.bentork.ev_system.controller;

import com.bentork.ev_system.dto.request.AdminNotificationDTO;
import com.bentork.ev_system.dto.request.FcmTokenDTO;
import com.bentork.ev_system.service.interfaces.IAdminNotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/notifications")
@PreAuthorize("hasAnyAuthority('ADMIN', 'ADMIN_STAFF', 'SALES_ADMIN', 'PRODUCTION_ADMIN', 'SCM_ADMIN', 'DEALER')")
public class AdminNotificationController {

    private final IAdminNotificationService notificationService;

    public AdminNotificationController(IAdminNotificationService notificationService) {
        this.notificationService = notificationService;
    }

    // --- Register Admin FCM Token (strictly own account only) ---
    @PostMapping("/{adminId:[0-9]+}/fcm-token")
    public ResponseEntity<?> registerAdminFcmToken(
            @PathVariable Long adminId,
            @RequestBody FcmTokenDTO tokenDto) {

        if (tokenDto == null || tokenDto.getFcmToken() == null || tokenDto.getFcmToken().trim().isEmpty()) {
            return ResponseEntity.badRequest().body("Token cannot be empty");
        }

        notificationService.registerFcmTokenForAdmin(adminId, tokenDto.getFcmToken(), getCurrentUserEmail());
        return ResponseEntity.ok("Admin FCM Token registered successfully");
    }

    // --- Get notifications for the authenticated admin ---
    @GetMapping("/my")
    public List<AdminNotificationDTO> getMyNotifications() {
        return notificationService.getMyNotifications(getCurrentUserEmail());
    }

    // Get all notifications for a given admin (strictly own account only)
    @GetMapping("/{adminId:[0-9]+}")
    public List<AdminNotificationDTO> getNotifications(@PathVariable Long adminId) {
        return notificationService.getNotificationsForAdmin(adminId, getCurrentUserEmail());
    }

    // Mark a notification as read (strictly own notification only)
    @PutMapping("/mark-read/{id:[0-9]+}")
    public void markNotificationAsRead(@PathVariable Long id) {
        notificationService.markAsReadForAdmin(id, getCurrentUserEmail());
    }

    private String getCurrentUserEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : null;
    }
}

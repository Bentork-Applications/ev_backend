package com.bentork.ev_system.controller;

import com.bentork.ev_system.dto.request.AdminLoginRequest;
import com.bentork.ev_system.dto.request.AdminSignupRequest;
import com.bentork.ev_system.dto.request.UpdateRoleRequest;
import com.bentork.ev_system.dto.response.AdminResponse;
import com.bentork.ev_system.dto.response.StaffCountResponse;
import com.bentork.ev_system.service.interfaces.IAdminAuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminAuthController {

    private final IAdminAuthService adminAuthService;

    @PostMapping("/signup")
    public ResponseEntity<?> registerAdmin(@Valid @RequestBody AdminSignupRequest request) {
        return ResponseEntity.ok(adminAuthService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<?> loginAdmin(@Valid @RequestBody AdminLoginRequest request) {
        return ResponseEntity.ok(adminAuthService.login(request));
    }

    @PreAuthorize("hasAuthority('ADMIN')")
    @GetMapping("/alladmin")
    public ResponseEntity<List<AdminResponse>> getAllAdmin(
            @RequestParam(required = false, defaultValue = "false") boolean includeInactive) {
        if (includeInactive) {
            return ResponseEntity.ok(adminAuthService.getAllAdmins(true));
        }
        return ResponseEntity.ok(adminAuthService.getAllAdmins());
    }

    @PreAuthorize("hasAuthority('ADMIN')")
    @GetMapping("/staff-count")
    public ResponseEntity<StaffCountResponse> getStaffCount() {
        return ResponseEntity.ok(adminAuthService.getStaffCount());
    }

    @PreAuthorize("hasAuthority('ADMIN')")
    @PutMapping("/update-role")
    public ResponseEntity<?> updateRole(@Valid @RequestBody UpdateRoleRequest request) {
        return ResponseEntity.ok(adminAuthService.updateRole(request));
    }

    @PostMapping("/request-otp")
    public ResponseEntity<?> requestOtp(@RequestParam String email) {
        adminAuthService.sendOtp(email);
        return ResponseEntity.ok("OTP sent to your email.");
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@RequestParam String email,
            @RequestParam String otp, @RequestParam String newPassword) {
        adminAuthService.resetPassword(email, otp, newPassword);
        return ResponseEntity.ok("Password reset successful.");
    }

    @PreAuthorize("hasAuthority('ADMIN')")
    @PutMapping("/deactivate/{id}")
    public ResponseEntity<?> deactivateAdmin(@PathVariable Long id) {
        try {
            adminAuthService.deactivateAdmin(id);
            return ResponseEntity.ok("Admin/Dealer deactivated successfully.");
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(e.getMessage());
        }
    }

    @PreAuthorize("hasAuthority('ADMIN')")
    @PutMapping("/reactivate/{id}")
    public ResponseEntity<?> reactivateAdmin(@PathVariable Long id) {
        try {
            adminAuthService.reactivateAdmin(id);
            return ResponseEntity.ok("Admin/Dealer reactivated successfully.");
        } catch (RuntimeException e) {
            return ResponseEntity.status(404).body(e.getMessage());
        }
    }
}
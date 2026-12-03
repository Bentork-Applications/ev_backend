package com.bentork.ev_system.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.bentork.ev_system.dto.response.StaffCountResponse;
import com.bentork.ev_system.service.interfaces.IAdminAuthService;

import lombok.RequiredArgsConstructor;

/**
 * Compatibility route for frontend clients calling /admin/staff-count without the /api prefix.
 */
@RestController
@RequiredArgsConstructor
public class AdminStaffController {

    private final IAdminAuthService adminAuthService;

    @PreAuthorize("hasAuthority('ADMIN')")
    @GetMapping("/admin/staff-count")
    public ResponseEntity<StaffCountResponse> getStaffCount() {
        return ResponseEntity.ok(adminAuthService.getStaffCount());
    }
}

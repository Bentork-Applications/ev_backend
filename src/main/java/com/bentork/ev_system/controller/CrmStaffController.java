package com.bentork.ev_system.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.bentork.ev_system.dto.response.CrmStaffResponse;
import com.bentork.ev_system.service.CrmStaffService;

import lombok.RequiredArgsConstructor;

/**
 * CRM-scoped staff directory endpoints for SALES_ADMIN and ADMIN.
 * Supports lead/opportunity assignment dropdowns and owner filters without
 * exposing full super-admin management routes (/api/admin/alladmin).
 */
@RestController
@RequestMapping({"/api/crm/staff", "/crm/staff"})
@RequiredArgsConstructor
public class CrmStaffController {

    private final CrmStaffService crmStaffService;

    @GetMapping({"", "/all", "/list"})
    @PreAuthorize("hasAnyAuthority('SALES_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getCrmStaff(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String query) {
        String effectiveSearch = (search != null && !search.trim().isEmpty()) ? search : query;
        try {
            List<CrmStaffResponse> staff = crmStaffService.getCrmStaff(role, effectiveSearch);
            return ResponseEntity.ok(staff);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/me")
    @PreAuthorize("hasAnyAuthority('SALES_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getCurrentStaffProfile() {
        try {
            return ResponseEntity.ok(crmStaffService.getCurrentStaffProfile(getCurrentUserEmail()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }

    @GetMapping("/{id:[0-9]+}")
    @PreAuthorize("hasAnyAuthority('SALES_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getCrmStaffById(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(crmStaffService.getCrmStaffById(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        }
    }

    private String getCurrentUserEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : null;
    }
}

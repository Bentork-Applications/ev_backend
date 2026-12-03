package com.bentork.ev_system.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.bentork.ev_system.service.IndiaMartService;
import com.bentork.ev_system.service.LeadService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping({"/api/crm/indiamart", "/crm/indiamart"})
@RequiredArgsConstructor
@Slf4j
public class CrmIndiaMartController {

    private final IndiaMartService indiaMartService;
    private final LeadService leadService;

    @GetMapping("/leads")
    @PreAuthorize("hasAnyAuthority('SALES_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getIndiaMartLeads(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Boolean paged) {
        if (Boolean.TRUE.equals(paged)) {
            return ResponseEntity.ok(leadService.getIndiaMartLeadsPaged(page, size));
        }
        return ResponseEntity.ok(leadService.getIndiaMartLeads());
    }

    @PostMapping("/sync")
    @PreAuthorize("hasAnyAuthority('SALES_ADMIN', 'ADMIN')")
    public ResponseEntity<?> syncLeads() {
        try {
            int count = indiaMartService.syncLeads();
            return ResponseEntity.ok("Successfully synced " + count + " new leads from IndiaMART.");
        } catch (Exception e) {
            log.error("Failed to sync leads from IndiaMART", e);
            return ResponseEntity.internalServerError().body("Error syncing leads: " + e.getMessage());
        }
    }
}

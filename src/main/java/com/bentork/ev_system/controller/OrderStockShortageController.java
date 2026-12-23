package com.bentork.ev_system.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.bentork.ev_system.dto.request.FulfillShortageRequestDTO;
import com.bentork.ev_system.service.OrderStockAllocationService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/admin/inventory/shortages")
@RequiredArgsConstructor
public class OrderStockShortageController {

    private final OrderStockAllocationService allocationService;

    @GetMapping
    @PreAuthorize("hasAnyAuthority('SCM_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getShortages(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) Long orderId) {
        try {
            return ResponseEntity.ok(allocationService.getRequirements(status, productId, orderId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyAuthority('SCM_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getShortageSummary() {
        return ResponseEntity.ok(allocationService.getShortageSummaryByProduct());
    }

    @GetMapping("/order/{orderId:[0-9]+}")
    @PreAuthorize("hasAnyAuthority('SCM_ADMIN', 'SALES_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getOrderAllocations(@PathVariable Long orderId) {
        return ResponseEntity.ok(allocationService.getOrderAllocations(orderId));
    }

    @PostMapping("/{id:[0-9]+}/fulfill")
    @PreAuthorize("hasAnyAuthority('SCM_ADMIN', 'ADMIN')")
    public ResponseEntity<?> fulfillShortage(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) FulfillShortageRequestDTO dto) {
        try {
            return ResponseEntity.ok(allocationService.fulfillShortage(id, dto, getCurrentUserEmail()));
        } catch (IllegalArgumentException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Stock requirement not found")) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
            }
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    private String getCurrentUserEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "system";
    }
}

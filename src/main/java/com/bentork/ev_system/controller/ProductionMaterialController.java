package com.bentork.ev_system.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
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

import com.bentork.ev_system.dto.request.ProductionMaterialConsumeRequestDTO;
import com.bentork.ev_system.dto.response.ProductionMaterialConsumeResponseDTO;
import com.bentork.ev_system.service.ProductionMaterialService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/production/materials")
@RequiredArgsConstructor
public class ProductionMaterialController {

    private final ProductionMaterialService productionMaterialService;

    @GetMapping("/available")
    @PreAuthorize("hasAnyAuthority('PRODUCTION_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getAvailableMaterials(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String itemType,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(productionMaterialService.getAvailableMaterials(category, itemType, q));
    }

    @PostMapping("/consume")
    @PreAuthorize("hasAnyAuthority('PRODUCTION_ADMIN', 'ADMIN')")
    public ResponseEntity<?> consumeMaterials(@Valid @RequestBody ProductionMaterialConsumeRequestDTO dto) {
        try {
            ProductionMaterialConsumeResponseDTO response =
                    productionMaterialService.consumeMaterials(dto, getCurrentUserEmail());
            return ResponseEntity.status(response.isDuplicateRequest() ? HttpStatus.OK : HttpStatus.CREATED)
                    .body(response);
        } catch (IllegalArgumentException e) {
            if (e.getMessage() != null && (e.getMessage().startsWith("Product not found")
                    || e.getMessage().startsWith("Order not found"))) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
            }
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/usage")
    @PreAuthorize("hasAnyAuthority('PRODUCTION_ADMIN', 'SCM_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getUsageHistory(
            @RequestParam(required = false) Long orderId,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ResponseEntity.ok(productionMaterialService.getUsageHistory(orderId, productId, fromDate, toDate));
    }

    @GetMapping("/usage/order/{orderId:[0-9]+}")
    @PreAuthorize("hasAnyAuthority('PRODUCTION_ADMIN', 'SCM_ADMIN', 'ADMIN')")
    public ResponseEntity<?> getUsageForOrder(@PathVariable Long orderId) {
        return ResponseEntity.ok(productionMaterialService.getUsageHistory(orderId, null, null, null));
    }

    private String getCurrentUserEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "system";
    }
}

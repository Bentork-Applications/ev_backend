package com.bentork.ev_system.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.bentork.ev_system.dto.response.ProductResponse;
import com.bentork.ev_system.repository.ProductRepository;
import com.bentork.ev_system.service.ProductService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/admin/inventory/products")
@RequiredArgsConstructor
public class InventoryController {

    private final ProductRepository productRepository;

    @GetMapping("/lookup")
    @PreAuthorize("hasAnyAuthority('SCM_ADMIN', 'SALES_ADMIN', 'PRODUCTION_ADMIN', 'ADMIN')")
    public ResponseEntity<ProductResponse> lookupProductByBarcode(@RequestParam String code) {
        if (code == null || code.trim().isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        return productRepository.findByBarcode(code.trim())
                .map(product -> ResponseEntity.ok(ProductService.toResponse(product)))
                .orElse(ResponseEntity.notFound().build());
    }
}

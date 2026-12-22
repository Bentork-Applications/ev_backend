package com.bentork.ev_system.service;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.bentork.ev_system.dto.request.ProductDTO;
import com.bentork.ev_system.dto.response.ProductResponse;
import com.bentork.ev_system.model.Product;
import com.bentork.ev_system.repository.ProductRepository;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceBarcodeTest {

    @Mock
    private ProductRepository productRepository;

    private ProductService productService;

    @BeforeEach
    void setUp() {
        productService = new ProductService(productRepository);
    }

    @Test
    @DisplayName("createProduct trims and persists barcode and rejects duplicate barcodes")
    void testCreateProduct_Barcode() {
        ProductDTO dto = new ProductDTO();
        dto.setName("LFP 48V");
        dto.setBarcode("  SKU-100  ");

        when(productRepository.existsByBarcode("SKU-100")).thenReturn(false);
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            p.setId(1L);
            return p;
        });

        ProductResponse created = productService.createProduct(dto, "scm@bentork.com");
        assertEquals("SKU-100", created.getBarcode());

        when(productRepository.existsByBarcode("SKU-100")).thenReturn(true);
        ProductDTO dup = new ProductDTO();
        dup.setName("Another");
        dup.setBarcode("SKU-100");
        assertThrows(IllegalArgumentException.class,
                () -> productService.createProduct(dup, "scm@bentork.com"));
    }

    @Test
    @DisplayName("updateProduct rejects blank name, duplicate name+modelNumber owned by another, and duplicate barcode")
    void testUpdateProduct_Guards() {
        Product existing = new Product();
        existing.setId(1L);
        existing.setName("Pack A");
        existing.setModelNumber("M1");
        existing.setBarcode("SKU-1");

        Product other = new Product();
        other.setId(2L);
        other.setName("Pack B");
        other.setModelNumber("M1");

        when(productRepository.findById(1L)).thenReturn(Optional.of(existing));

        ProductDTO blankName = new ProductDTO();
        blankName.setName("   ");
        assertThrows(IllegalArgumentException.class,
                () -> productService.updateProduct(1L, blankName, "scm@bentork.com"));

        when(productRepository.findByNameAndModelNumber("Pack B", "M1")).thenReturn(List.of(other));
        ProductDTO dupModel = new ProductDTO();
        dupModel.setName("Pack B");
        assertThrows(IllegalArgumentException.class,
                () -> productService.updateProduct(1L, dupModel, "scm@bentork.com"));

        // Reset in-memory mutation check using fresh entity
        existing.setName("Pack A");
        when(productRepository.existsByBarcode("SKU-2")).thenReturn(true);
        ProductDTO dupBarcode = new ProductDTO();
        dupBarcode.setBarcode("SKU-2");
        assertThrows(IllegalArgumentException.class,
                () -> productService.updateProduct(1L, dupBarcode, "scm@bentork.com"));
    }
}

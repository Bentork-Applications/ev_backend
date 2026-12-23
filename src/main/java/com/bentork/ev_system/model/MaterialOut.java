package com.bentork.ev_system.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.bentork.ev_system.enums.MaterialOutSourceType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "material_out", indexes = {
        @Index(name = "idx_material_out_order", columnList = "reference_order_id"),
        @Index(name = "idx_material_out_order_item", columnList = "reference_order_item_id"),
        @Index(name = "idx_material_out_source_type", columnList = "source_type")
})
@Getter
@Setter
public class MaterialOut {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String issueNumber;

    @ManyToOne
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private Integer quantity;

    @Column(nullable = false)
    private String purpose;

    @Column(nullable = false)
    private String issuedTo;

    @Column(nullable = false)
    private String issuedByEmail;

    @Column(nullable = false)
    private LocalDate issueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 40)
    private MaterialOutSourceType sourceType = MaterialOutSourceType.MANUAL_SCM;

    @Column(name = "auto_deducted", nullable = false)
    private boolean autoDeducted = false;

    @Column(name = "reference_order_id")
    private Long referenceOrderId;

    @Column(name = "reference_order_number", length = 64)
    private String referenceOrderNumber;

    @Column(name = "reference_order_item_id")
    private Long referenceOrderItemId;

    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.sourceType == null) {
            this.sourceType = MaterialOutSourceType.MANUAL_SCM;
        }
        this.createdAt = LocalDateTime.now();
    }
}

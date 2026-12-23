package com.bentork.ev_system.dto.response;

import java.time.LocalDate;
import java.time.LocalDateTime;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class MaterialOutResponseDTO {
    private Long id;
    private String issueNumber;
    private ProductResponse product;
    private Integer quantity;
    private String purpose;
    private String issuedTo;
    private String issuedByEmail;
    private LocalDate issueDate;
    private String sourceType;
    private boolean autoDeducted;
    private Long referenceOrderId;
    private String referenceOrderNumber;
    private Long referenceOrderItemId;
    private String notes;
    private LocalDateTime createdAt;
}

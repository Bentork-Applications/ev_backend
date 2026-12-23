package com.bentork.ev_system.dto.response;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderStockRequirementResponseDTO {
    private Long id;
    private Long orderId;
    private String orderNumber;
    private Long orderItemId;
    private ProductResponse product;
    private String productDetails;
    private Integer requiredQuantity;
    private Integer availableAtCheck;
    private Integer currentAvailableStock;
    private Integer deductedQuantity;
    private Integer shortageQuantity;
    private Integer netDeficitAtCheck;
    private String status;
    private Long lastMaterialOutId;
    private LocalDateTime resolvedAt;
    private String resolvedByEmail;
    private String notes;
    private String message;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

package com.bentork.ev_system.dto.response;

import java.util.List;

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
public class ProductShortageSummaryDTO {
    private Long productId;
    private String productName;
    private String barcode;
    private String category;
    private String unit;
    private Integer currentAvailableStock;
    private Integer totalShortageQuantity;
    private Integer recommendedPurchaseQuantity;
    private Integer affectedOrderCount;
    private List<String> orderNumbers;
    private String message;
}

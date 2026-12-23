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
public class ProductionMaterialConsumeResponseDTO {
    private Long orderId;
    private String orderNumber;
    private boolean duplicateRequest;
    private List<ConsumedItemResult> items;

    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ConsumedItemResult {
        private MaterialOutResponseDTO materialOut;
        private Integer remainingStock;
        private String message;
    }
}

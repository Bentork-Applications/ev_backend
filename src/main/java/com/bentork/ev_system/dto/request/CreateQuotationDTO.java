package com.bentork.ev_system.dto.request;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateQuotationDTO {

    private Long opportunityId;
    private Long companyId;
    private Double discount;
    private String validUntil; // yyyy-MM-dd
    private String termsAndConditions;
    private List<QuotationLineItemDTO> items;

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class QuotationLineItemDTO {
        private Long productId;
        private String productDescription;
        private Integer quantity;
        private Double unitPrice;
    }
}

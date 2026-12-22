package com.bentork.ev_system.dto.response;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockLedgerEntryDTO {
    private Long id;
    private Long productId;
    private String productName;
    private String transactionType;
    private Integer quantity;
    private String referenceId;
    private LocalDateTime transactionDate;
    private String createdByEmail;
    private LocalDateTime createdAt;
}

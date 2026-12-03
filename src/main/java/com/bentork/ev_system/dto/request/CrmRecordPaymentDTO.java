package com.bentork.ev_system.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CrmRecordPaymentDTO {

    @NotNull(message = "Payment amount is required")
    @DecimalMin(value = "0.01", message = "Payment amount must be greater than zero")
    private Double amount;

    @JsonAlias({"method", "payment_method"})
    private String paymentMethod; // e.g., "bank_transfer", "upi", "cheque", "cash"

    @JsonAlias({"reference", "refNumber", "reference_number", "transactionId"})
    private String referenceNumber; // Transaction/cheque reference

    @JsonAlias({"note", "remark", "remarks"})
    private String notes;
}

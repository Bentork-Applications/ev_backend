package com.bentork.ev_system.dto.request;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ProductionMaterialConsumeRequestDTO {

    private Long orderId; // Optional: link consumption to a specific order

    private String purpose; // Optional: defaults to "Production Consumption"

    private String notes;

    @Size(max = 80, message = "idempotencyKey must be at most 80 characters")
    private String idempotencyKey;

    @NotEmpty(message = "At least one material item is required")
    @Valid
    private List<Item> items;

    @Getter
    @Setter
    public static class Item {
        @NotNull(message = "Product ID is required")
        private Long productId;

        @NotNull(message = "Quantity is required")
        @Min(value = 1, message = "Quantity must be at least 1")
        private Integer quantity;

        private String notes;
    }
}

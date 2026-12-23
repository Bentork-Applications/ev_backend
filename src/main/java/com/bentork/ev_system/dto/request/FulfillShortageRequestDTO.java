package com.bentork.ev_system.dto.request;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class FulfillShortageRequestDTO {

    @Min(value = 1, message = "Fulfillment quantity must be at least 1")
    private Integer quantity;

    private String notes;
}

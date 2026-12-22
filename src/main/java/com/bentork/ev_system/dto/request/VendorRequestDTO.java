package com.bentork.ev_system.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class VendorRequestDTO {

    @NotBlank(message = "Vendor name is required")
    private String name;

    private String companyName;

    @Pattern(regexp = "^$|^[0-9A-Za-z]{15}$", message = "GST number must be 15 alphanumeric characters")
    private String gstNumber;

    private String contactPerson;

    @Pattern(regexp = "^$|^[0-9+\\-\\s]{7,20}$", message = "Invalid contact number format")
    private String contactNumber;

    @Email(message = "Invalid email format")
    private String email;

    private String address;
    private String bankDetails;
    private String paymentTerms;
}

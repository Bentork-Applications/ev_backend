package com.bentork.ev_system.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateLeadDTO {

    @JsonAlias({"leadTitle", "lead_title"})
    private String title;

    private String source;
    private String status;
    private Long companyId;

    @JsonAlias({"company", "company_name"})
    private String companyName;

    private Long contactId;

    @JsonAlias({"contact_name"})
    private String contactName;

    @JsonAlias({"contactPhone", "contact_phone", "mobile", "mobileNumber"})
    private String phone;

    @JsonAlias({"contactEmail", "contact_email"})
    private String email;

    @JsonAlias({"contactDesignation", "contact_designation", "jobTitle"})
    private String designation;

    @JsonAlias({"product_interest", "interestedProduct", "product"})
    private String productInterest;

    private String city;
    private String state;
    private Double estimatedValue;
    private String notes;
    private String nextFollowUpDate; // yyyy-MM-dd
    private String nextFollowUpTime; // HH:mm or HH:mm:ss
    private String tags;

    @JsonAlias({"assignedTo", "ownerId"})
    private Long ownerAdminId;

    @JsonAlias({"reason"})
    private String lostReason;
}

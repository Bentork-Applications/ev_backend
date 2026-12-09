package com.bentork.ev_system.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateOpportunityDTO {

    private Long leadId;
    private Long companyId;
    private Long contactId;
    private String title;
    private Double value;
    private String expectedCloseDate; // yyyy-MM-dd
    private Integer probability;
    private String notes;

    @JsonAlias({"assignedTo", "ownerId", "targetOwnerAdminId"})
    private Long ownerAdminId;
}

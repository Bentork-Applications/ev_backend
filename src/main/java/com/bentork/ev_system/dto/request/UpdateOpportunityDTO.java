package com.bentork.ev_system.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class UpdateOpportunityDTO {

    private String title;
    private Long companyId;
    private Long contactId;
    private Long leadId;
    private Double value;
    private String expectedCloseDate; // yyyy-MM-dd
    private Integer probability;
    private String notes;
    private String stage;

    @JsonAlias({"reason"})
    private String lostReason;

    @JsonAlias({"assignedTo", "ownerId"})
    private Long ownerAdminId;
}

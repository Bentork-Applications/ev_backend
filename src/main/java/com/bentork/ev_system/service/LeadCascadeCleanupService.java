package com.bentork.ev_system.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bentork.ev_system.repository.ActivityRepository;
import com.bentork.ev_system.repository.CampaignMembershipRepository;
import com.bentork.ev_system.repository.CampaignMessageRepository;
import com.bentork.ev_system.repository.ContactSuppressionRepository;
import com.bentork.ev_system.repository.OpportunityRepository;
import com.bentork.ev_system.repository.RequirementRepository;
import com.bentork.ev_system.repository.followup.LeadFollowUpDeliveryLogRepository;
import com.bentork.ev_system.repository.followup.LeadFollowUpMessageRepository;
import com.bentork.ev_system.repository.followup.LeadFollowUpRoundLeadRepository;
import com.bentork.ev_system.repository.followup.LeadImportBatchLeadRepository;

import lombok.RequiredArgsConstructor;

/**
 * Handles foreign-key dependent cleanup prior to deleting a Lead record
 * so deleting a lead does not fail with constraint violations.
 */
@Service
@RequiredArgsConstructor
public class LeadCascadeCleanupService {

    private final LeadFollowUpDeliveryLogRepository followUpDeliveryLogRepository;
    private final LeadFollowUpMessageRepository followUpMessageRepository;
    private final LeadFollowUpRoundLeadRepository followUpRoundLeadRepository;
    private final LeadImportBatchLeadRepository importBatchLeadRepository;
    private final CampaignMessageRepository campaignMessageRepository;
    private final CampaignMembershipRepository campaignMembershipRepository;
    private final ContactSuppressionRepository contactSuppressionRepository;
    private final ActivityRepository activityRepository;
    private final RequirementRepository requirementRepository;
    private final OpportunityRepository opportunityRepository;

    @Transactional
    public void cleanupDependenciesBeforeDelete(Long leadId) {
        // Delete non-nullable child campaign & follow-up rows in child-first order
        followUpDeliveryLogRepository.deleteByLeadId(leadId);
        followUpMessageRepository.deleteByLeadId(leadId);
        followUpRoundLeadRepository.deleteByLeadId(leadId);
        importBatchLeadRepository.deleteByLeadId(leadId);
        campaignMessageRepository.deleteByLeadId(leadId);
        campaignMembershipRepository.deleteByLeadId(leadId);

        // Nullify nullable FK references to preserve historical records
        contactSuppressionRepository.nullifyLead(leadId);
        activityRepository.nullifyLead(leadId);
        requirementRepository.nullifyLead(leadId);
        opportunityRepository.nullifyLead(leadId);
    }
}

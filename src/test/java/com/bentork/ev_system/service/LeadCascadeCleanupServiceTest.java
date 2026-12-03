package com.bentork.ev_system.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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

import static org.mockito.Mockito.inOrder;

@ExtendWith(MockitoExtension.class)
class LeadCascadeCleanupServiceTest {

    @Mock
    private LeadFollowUpDeliveryLogRepository followUpDeliveryLogRepository;
    @Mock
    private LeadFollowUpMessageRepository followUpMessageRepository;
    @Mock
    private LeadFollowUpRoundLeadRepository followUpRoundLeadRepository;
    @Mock
    private LeadImportBatchLeadRepository importBatchLeadRepository;
    @Mock
    private CampaignMessageRepository campaignMessageRepository;
    @Mock
    private CampaignMembershipRepository campaignMembershipRepository;
    @Mock
    private ContactSuppressionRepository contactSuppressionRepository;
    @Mock
    private ActivityRepository activityRepository;
    @Mock
    private RequirementRepository requirementRepository;
    @Mock
    private OpportunityRepository opportunityRepository;

    @Test
    @DisplayName("cleanupDependenciesBeforeDelete deletes child logs/messages before round-leads and nullifies nullable FKs")
    void testCleanupOrder() {
        LeadCascadeCleanupService service = new LeadCascadeCleanupService(
                followUpDeliveryLogRepository,
                followUpMessageRepository,
                followUpRoundLeadRepository,
                importBatchLeadRepository,
                campaignMessageRepository,
                campaignMembershipRepository,
                contactSuppressionRepository,
                activityRepository,
                requirementRepository,
                opportunityRepository);

        service.cleanupDependenciesBeforeDelete(77L);

        InOrder order = inOrder(
                followUpDeliveryLogRepository,
                followUpMessageRepository,
                followUpRoundLeadRepository,
                importBatchLeadRepository,
                campaignMessageRepository,
                campaignMembershipRepository,
                contactSuppressionRepository,
                activityRepository,
                requirementRepository,
                opportunityRepository);

        order.verify(followUpDeliveryLogRepository).deleteByLeadId(77L);
        order.verify(followUpMessageRepository).deleteByLeadId(77L);
        order.verify(followUpRoundLeadRepository).deleteByLeadId(77L);
        order.verify(importBatchLeadRepository).deleteByLeadId(77L);
        order.verify(campaignMessageRepository).deleteByLeadId(77L);
        order.verify(campaignMembershipRepository).deleteByLeadId(77L);
        order.verify(contactSuppressionRepository).nullifyLead(77L);
        order.verify(activityRepository).nullifyLead(77L);
        order.verify(requirementRepository).nullifyLead(77L);
        order.verify(opportunityRepository).nullifyLead(77L);
    }
}

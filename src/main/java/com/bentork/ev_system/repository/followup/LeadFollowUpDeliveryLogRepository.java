package com.bentork.ev_system.repository.followup;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.bentork.ev_system.model.followup.LeadFollowUpDeliveryLog;

@Repository
public interface LeadFollowUpDeliveryLogRepository extends JpaRepository<LeadFollowUpDeliveryLog, Long> {

    List<LeadFollowUpDeliveryLog> findByMessageIdOrderByCreatedAtAsc(Long messageId);

    @Modifying
    @Query("DELETE FROM LeadFollowUpDeliveryLog d WHERE d.message.id IN (SELECT m.id FROM LeadFollowUpMessage m WHERE m.lead.id = :leadId)")
    void deleteByLeadId(@Param("leadId") Long leadId);
}


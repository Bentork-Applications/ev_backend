package com.bentork.ev_system.repository.followup;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.bentork.ev_system.model.followup.LeadFollowUpMessage;

@Repository
public interface LeadFollowUpMessageRepository extends JpaRepository<LeadFollowUpMessage, Long> {

    Optional<LeadFollowUpMessage> findByIdempotencyKey(String idempotencyKey);

    boolean existsByIdempotencyKey(String idempotencyKey);

    Page<LeadFollowUpMessage> findByRoundIdOrderByCreatedAtDesc(Long roundId, Pageable pageable);

    List<LeadFollowUpMessage> findByRoundIdAndStatus(Long roundId, String status);

    long countByRoundIdAndStatus(Long roundId, String status);

    long countByRoundId(Long roundId);

    @Modifying
    @Query("DELETE FROM LeadFollowUpMessage m WHERE m.lead.id = :leadId")
    void deleteByLeadId(@Param("leadId") Long leadId);
}


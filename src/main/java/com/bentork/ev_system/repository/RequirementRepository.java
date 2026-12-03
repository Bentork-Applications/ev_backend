package com.bentork.ev_system.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.bentork.ev_system.model.Requirement;

@Repository
public interface RequirementRepository extends JpaRepository<Requirement, Long> {

    List<Requirement> findByLeadIdOrderByCreatedAtDesc(Long leadId);

    List<Requirement> findByCompanyIdOrderByCreatedAtDesc(Long companyId);

    @Modifying
    @Query("UPDATE Requirement r SET r.lead = null WHERE r.lead.id = :leadId")
    void nullifyLead(@Param("leadId") Long leadId);
}

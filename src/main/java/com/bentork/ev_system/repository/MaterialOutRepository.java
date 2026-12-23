package com.bentork.ev_system.repository;

import com.bentork.ev_system.enums.MaterialOutSourceType;
import com.bentork.ev_system.model.MaterialOut;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface MaterialOutRepository extends JpaRepository<MaterialOut, Long> {
    Optional<MaterialOut> findByIssueNumber(String issueNumber);

    Optional<MaterialOut> findByIdempotencyKey(String idempotencyKey);

    List<MaterialOut> findByIdempotencyKeyStartingWithOrderByIdAsc(String prefix);

    List<MaterialOut> findByReferenceOrderIdOrderByCreatedAtDesc(Long referenceOrderId);

    @Query("SELECT m FROM MaterialOut m " +
           "WHERE (:sourceType IS NULL OR m.sourceType = :sourceType) " +
           "AND (:orderId IS NULL OR m.referenceOrderId = :orderId) " +
           "AND (:productId IS NULL OR m.product.id = :productId) " +
           "AND (:autoDeducted IS NULL OR m.autoDeducted = :autoDeducted) " +
           "AND (:fromDate IS NULL OR m.issueDate >= :fromDate) " +
           "AND (:toDate IS NULL OR m.issueDate <= :toDate) " +
           "ORDER BY m.createdAt DESC")
    List<MaterialOut> findFiltered(
            @Param("sourceType") MaterialOutSourceType sourceType,
            @Param("orderId") Long orderId,
            @Param("productId") Long productId,
            @Param("autoDeducted") Boolean autoDeducted,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate);
}

package com.bentork.ev_system.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.bentork.ev_system.enums.StockAllocationStatus;
import com.bentork.ev_system.model.OrderStockRequirement;

@Repository
public interface OrderStockRequirementRepository extends JpaRepository<OrderStockRequirement, Long> {

    Optional<OrderStockRequirement> findByOrderItemId(Long orderItemId);

    List<OrderStockRequirement> findByOrderIdOrderByIdAsc(Long orderId);

    List<OrderStockRequirement> findByOrderIdIn(Collection<Long> orderIds);

    @Query("SELECT r FROM OrderStockRequirement r " +
           "LEFT JOIN FETCH r.product " +
           "LEFT JOIN FETCH r.order " +
           "WHERE (:status IS NULL OR r.status = :status) " +
           "AND (:productId IS NULL OR r.product.id = :productId) " +
           "AND (:orderId IS NULL OR r.order.id = :orderId) " +
           "ORDER BY r.createdAt DESC")
    List<OrderStockRequirement> findFiltered(
            @Param("status") StockAllocationStatus status,
            @Param("productId") Long productId,
            @Param("orderId") Long orderId);

    List<OrderStockRequirement> findByStatusInOrderByCreatedAtAsc(Collection<StockAllocationStatus> statuses);

    List<OrderStockRequirement> findByProductIdAndStatusInOrderByCreatedAtAsc(
            Long productId, Collection<StockAllocationStatus> statuses);
}

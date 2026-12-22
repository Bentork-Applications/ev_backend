package com.bentork.ev_system.repository;

import com.bentork.ev_system.model.StockLedger;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StockLedgerRepository extends JpaRepository<StockLedger, Long> {

    List<StockLedger> findByProductIdOrderByTransactionDateDesc(Long productId);

    @Query("SELECT COALESCE(SUM(CASE WHEN sl.transactionType = com.bentork.ev_system.enums.StockTransactionType.IN THEN sl.quantity ELSE 0 END), 0L) - " +
           "COALESCE(SUM(CASE WHEN sl.transactionType = com.bentork.ev_system.enums.StockTransactionType.OUT THEN sl.quantity ELSE 0 END), 0L) + " +
           "COALESCE(SUM(CASE WHEN sl.transactionType = com.bentork.ev_system.enums.StockTransactionType.ADJUSTMENT THEN sl.quantity ELSE 0 END), 0L) " +
           "FROM StockLedger sl WHERE sl.product.id = :productId")
    Long getAvailableStockByProductId(@Param("productId") Long productId);

    @Query("SELECT sl.product.id, " +
           "COALESCE(SUM(CASE WHEN sl.transactionType = com.bentork.ev_system.enums.StockTransactionType.IN THEN sl.quantity ELSE 0 END), 0L) - " +
           "COALESCE(SUM(CASE WHEN sl.transactionType = com.bentork.ev_system.enums.StockTransactionType.OUT THEN sl.quantity ELSE 0 END), 0L) + " +
           "COALESCE(SUM(CASE WHEN sl.transactionType = com.bentork.ev_system.enums.StockTransactionType.ADJUSTMENT THEN sl.quantity ELSE 0 END), 0L) " +
           "FROM StockLedger sl GROUP BY sl.product.id")
    List<Object[]> getAllAvailableStocks();
}

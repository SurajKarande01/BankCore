package com.bankcore.repository;

import com.bankcore.entity.TransactionRecord;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface TransactionRepository extends JpaRepository<TransactionRecord, Long> {

       Optional<TransactionRecord> findByTransactionReference(String transactionReference);

       // Half-open [startDate, endDate) range with deterministic (createdAt, id)
       // tie-breaking
       @Query("SELECT t FROM TransactionRecord t WHERE (t.sourceAccountId = :accountId OR t.destinationAccountId = :accountId) "
                     +
                     "AND t.status = com.bankcore.entity.enums.TransactionStatus.SUCCESS " +
                     "AND t.createdAt >= :startDate AND t.createdAt < :endDate ORDER BY t.createdAt ASC, t.id ASC")
       List<TransactionRecord> findStatementTransactions(
                     @Param("accountId") Long accountId,
                     @Param("startDate") LocalDateTime startDate,
                     @Param("endDate") LocalDateTime endDate);

       @Query("SELECT t FROM TransactionRecord t WHERE (t.sourceAccountId = :accountId OR t.destinationAccountId = :accountId) "
                     +
                     "AND t.status = com.bankcore.entity.enums.TransactionStatus.SUCCESS " +
                     "AND t.createdAt < :beforeDate ORDER BY t.createdAt DESC, t.id DESC")
       List<TransactionRecord> findLatestTransactionBefore(
                     @Param("accountId") Long accountId,
                     @Param("beforeDate") LocalDateTime beforeDate,
                     Pageable pageable);

       @Query("SELECT t FROM TransactionRecord t WHERE (t.sourceAccountId = :accountId OR t.destinationAccountId = :accountId) "
                     +
                     "AND t.status = com.bankcore.entity.enums.TransactionStatus.SUCCESS " +
                     "AND t.createdAt >= :fromDate ORDER BY t.createdAt ASC, t.id ASC")
       List<TransactionRecord> findEarliestTransactionFrom(
                     @Param("accountId") Long accountId,
                     @Param("fromDate") LocalDateTime fromDate,
                     Pageable pageable);

       // Latest transactions first with deterministic tie-breaker (bounded via
       // Pageable)
       @Query("SELECT t FROM TransactionRecord t WHERE t.sourceAccountId = :accountId OR t.destinationAccountId = :accountId "
                     +
                     "ORDER BY t.createdAt DESC, t.id DESC")
       List<TransactionRecord> findRecentTransactions(@Param("accountId") Long accountId, Pageable pageable);
}

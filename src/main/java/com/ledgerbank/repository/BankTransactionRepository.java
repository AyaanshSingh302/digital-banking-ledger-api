package com.ledgerbank.repository;

import com.ledgerbank.domain.entity.BankTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM BankTransaction t WHERE t.id = :id")
    Optional<BankTransaction> findByIdForUpdate(@Param("id") UUID id);

    Optional<BankTransaction> findByReferenceCode(String referenceCode);

    @Query("SELECT t FROM BankTransaction t WHERE t.sourceAccountId = :accountId OR t.destinationAccountId = :accountId ORDER BY t.createdAt DESC")
    Page<BankTransaction> findByAccountInvolvement(@Param("accountId") UUID accountId, Pageable pageable);
}

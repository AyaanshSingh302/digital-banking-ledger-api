package com.ledgerbank.repository;

import com.ledgerbank.domain.entity.Account;
import com.ledgerbank.domain.enums.AccountStatus;
import com.ledgerbank.domain.enums.AccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    /**
     * Acquires a database row-level exclusive lock (SELECT ... FOR UPDATE).
     * Callers handling multiple accounts MUST invoke this in ascending UUID order
     * to guarantee deadlock freedom across concurrent bidirectional transfers.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") UUID id);

    Optional<Account> findByAccountNumber(String accountNumber);

    boolean existsByAccountNumber(String accountNumber);

    Page<Account> findByOwnerId(UUID ownerId, Pageable pageable);

    Page<Account> findByAccountTypeNot(AccountType accountType, Pageable pageable);

    Page<Account> findByAccountTypeNotAndStatus(AccountType accountType, AccountStatus status, Pageable pageable);

    Page<Account> findByOwnerIdAndStatus(UUID ownerId, AccountStatus status, Pageable pageable);
}

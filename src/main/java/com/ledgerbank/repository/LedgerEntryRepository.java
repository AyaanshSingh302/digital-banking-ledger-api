package com.ledgerbank.repository;

import com.ledgerbank.domain.entity.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    Page<LedgerEntry> findByAccountIdOrderByCreatedAtDesc(UUID accountId, Pageable pageable);

    List<LedgerEntry> findByTransactionIdOrderByEntryTypeAsc(UUID transactionId);

    @Query("SELECT COALESCE(SUM(l.signedAmount), 0) FROM LedgerEntry l")
    BigDecimal sumAllSignedAmounts();

    @Query(
            value = "SELECT COUNT(*) FROM ("
                    + "SELECT transaction_id FROM ledger_entries GROUP BY transaction_id HAVING SUM(signed_amount) <> 0"
                    + ") unbalanced",
            nativeQuery = true
    )
    long countUnbalancedTransactions();

    @Query(
            value = "SELECT a.id FROM accounts a LEFT JOIN ledger_entries l ON a.id = l.account_id "
                    + "GROUP BY a.id, a.balance HAVING a.balance <> COALESCE(SUM(l.signed_amount), 0)",
            nativeQuery = true
    )
    List<UUID> findAccountIdsWithBalanceMismatch();
}

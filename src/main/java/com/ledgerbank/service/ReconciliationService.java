package com.ledgerbank.service;

import com.ledgerbank.dto.audit.ReconciliationReportResponse;
import com.ledgerbank.repository.BankTransactionRepository;
import com.ledgerbank.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ReconciliationService {

    private final LedgerEntryRepository ledgerEntryRepository;
    private final BankTransactionRepository transactionRepository;

    public ReconciliationService(
            LedgerEntryRepository ledgerEntryRepository,
            BankTransactionRepository transactionRepository
    ) {
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.transactionRepository = transactionRepository;
    }

    @Transactional(readOnly = true)
    public ReconciliationReportResponse reconcile() {
        BigDecimal netSum = ledgerEntryRepository.sumAllSignedAmounts();
        long unbalancedTxCount = ledgerEntryRepository.countUnbalancedTransactions();
        List<UUID> mismatchedAccounts = ledgerEntryRepository.findAccountIdsWithBalanceMismatch();
        long totalTransactions = transactionRepository.count();
        long totalEntries = ledgerEntryRepository.count();

        boolean balanced = netSum.compareTo(BigDecimal.ZERO) == 0
                && unbalancedTxCount == 0
                && mismatchedAccounts.isEmpty();

        return new ReconciliationReportResponse(
                balanced,
                netSum,
                totalTransactions,
                totalEntries,
                unbalancedTxCount,
                mismatchedAccounts,
                Instant.now()
        );
    }
}

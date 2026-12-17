package com.ledgerbank.dto.audit;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReconciliationReportResponse(
        boolean balanced,
        BigDecimal netSystemSum,
        long totalTransactions,
        long totalLedgerEntries,
        long unbalancedTransactionCount,
        List<UUID> mismatchedAccountIds,
        Instant checkedAt
) {
}

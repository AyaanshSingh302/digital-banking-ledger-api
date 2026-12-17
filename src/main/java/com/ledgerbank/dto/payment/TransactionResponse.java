package com.ledgerbank.dto.payment;

import com.ledgerbank.domain.entity.BankTransaction;
import com.ledgerbank.domain.entity.LedgerEntry;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.TransactionStatus;
import com.ledgerbank.domain.enums.TransactionType;
import com.ledgerbank.dto.account.LedgerEntryResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TransactionResponse(
        UUID id,
        String referenceCode,
        String idempotencyKey,
        TransactionType transactionType,
        TransactionStatus status,
        BigDecimal amount,
        CurrencyCode currency,
        UUID sourceAccountId,
        UUID destinationAccountId,
        String description,
        UUID initiatedBy,
        UUID reversedByTransactionId,
        UUID originalTransactionId,
        Instant createdAt,
        List<LedgerEntryResponse> entries
) {
    public static TransactionResponse from(BankTransaction tx, List<LedgerEntry> entries) {
        return new TransactionResponse(
                tx.getId(),
                tx.getReferenceCode(),
                tx.getIdempotencyKey(),
                tx.getTransactionType(),
                tx.getStatus(),
                tx.getAmount(),
                tx.getCurrency(),
                tx.getSourceAccountId(),
                tx.getDestinationAccountId(),
                tx.getDescription(),
                tx.getInitiatedBy(),
                tx.getReversedByTransactionId(),
                tx.getOriginalTransactionId(),
                tx.getCreatedAt(),
                entries.stream().map(LedgerEntryResponse::from).toList()
        );
    }
}

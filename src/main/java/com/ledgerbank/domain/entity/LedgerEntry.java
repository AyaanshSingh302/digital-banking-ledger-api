package com.ledgerbank.domain.entity;

import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.EntryType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, updatable = false, length = 16)
    private EntryType entryType;

    @Column(nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(name = "signed_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal signedAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "balance_after", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal balanceAfter;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {
    }

    public static LedgerEntry debit(UUID transactionId, Account account, BigDecimal amount) {
        BigDecimal normalized = Account.normalize(amount);
        return new LedgerEntry(
                transactionId,
                account.getId(),
                EntryType.DEBIT,
                normalized,
                normalized.negate(),
                account.getCurrency(),
                account.getBalance()
        );
    }

    public static LedgerEntry credit(UUID transactionId, Account account, BigDecimal amount) {
        BigDecimal normalized = Account.normalize(amount);
        return new LedgerEntry(
                transactionId,
                account.getId(),
                EntryType.CREDIT,
                normalized,
                normalized,
                account.getCurrency(),
                account.getBalance()
        );
    }

    private LedgerEntry(
            UUID transactionId,
            UUID accountId,
            EntryType entryType,
            BigDecimal amount,
            BigDecimal signedAmount,
            CurrencyCode currency,
            BigDecimal balanceAfter
    ) {
        this.transactionId = transactionId;
        this.accountId = accountId;
        this.entryType = entryType;
        this.amount = amount;
        this.signedAmount = signedAmount;
        this.currency = currency;
        this.balanceAfter = Account.normalize(balanceAfter);
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public EntryType getEntryType() {
        return entryType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getSignedAmount() {
        return signedAmount;
    }

    public CurrencyCode getCurrency() {
        return currency;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

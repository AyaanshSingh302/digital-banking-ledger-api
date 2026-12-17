package com.ledgerbank.domain.entity;

import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.TransactionStatus;
import com.ledgerbank.domain.enums.TransactionType;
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
@Table(name = "bank_transactions")
public class BankTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "reference_code", nullable = false, unique = true, length = 48)
    private String referenceCode;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, length = 24)
    private TransactionType transactionType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private TransactionStatus status = TransactionStatus.COMPLETED;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "source_account_id", nullable = false)
    private UUID sourceAccountId;

    @Column(name = "destination_account_id", nullable = false)
    private UUID destinationAccountId;

    @Column(length = 255)
    private String description;

    @Column(name = "initiated_by", nullable = false)
    private UUID initiatedBy;

    @Column(name = "reversed_by_transaction_id")
    private UUID reversedByTransactionId;

    @Column(name = "original_transaction_id")
    private UUID originalTransactionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BankTransaction() {
    }

    public BankTransaction(
            String referenceCode,
            String idempotencyKey,
            TransactionType transactionType,
            BigDecimal amount,
            CurrencyCode currency,
            UUID sourceAccountId,
            UUID destinationAccountId,
            String description,
            UUID initiatedBy,
            UUID originalTransactionId
    ) {
        this.referenceCode = referenceCode;
        this.idempotencyKey = idempotencyKey;
        this.transactionType = transactionType;
        this.status = TransactionStatus.COMPLETED;
        this.amount = Account.normalize(amount);
        this.currency = currency;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.description = description;
        this.initiatedBy = initiatedBy;
        this.originalTransactionId = originalTransactionId;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public void markReversed(UUID reversalTransactionId) {
        this.status = TransactionStatus.REVERSED;
        this.reversedByTransactionId = reversalTransactionId;
    }

    public UUID getId() {
        return id;
    }

    public String getReferenceCode() {
        return referenceCode;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public TransactionType getTransactionType() {
        return transactionType;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public CurrencyCode getCurrency() {
        return currency;
    }

    public UUID getSourceAccountId() {
        return sourceAccountId;
    }

    public UUID getDestinationAccountId() {
        return destinationAccountId;
    }

    public String getDescription() {
        return description;
    }

    public UUID getInitiatedBy() {
        return initiatedBy;
    }

    public UUID getReversedByTransactionId() {
        return reversedByTransactionId;
    }

    public UUID getOriginalTransactionId() {
        return originalTransactionId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

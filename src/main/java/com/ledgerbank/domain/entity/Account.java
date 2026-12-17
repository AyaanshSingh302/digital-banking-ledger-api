package com.ledgerbank.domain.entity;

import com.ledgerbank.domain.enums.AccountStatus;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.exception.AccountStateException;
import com.ledgerbank.exception.InsufficientFundsException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class Account {

    public static final int MONETARY_SCALE = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "account_number", nullable = false, unique = true, length = 32)
    private String accountNumber;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 24)
    private AccountType accountType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private CurrencyCode currency;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance = BigDecimal.ZERO.setScale(MONETARY_SCALE, RoundingMode.UNNECESSARY);

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private AccountStatus status = AccountStatus.ACTIVE;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Account() {
    }

    public Account(String accountNumber, UUID ownerId, AccountType accountType, CurrencyCode currency) {
        this.accountNumber = accountNumber;
        this.ownerId = ownerId;
        this.accountType = accountType;
        this.currency = currency;
        this.balance = BigDecimal.ZERO.setScale(MONETARY_SCALE, RoundingMode.UNNECESSARY);
        this.status = AccountStatus.ACTIVE;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
        this.balance = normalize(this.balance);
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
        this.balance = normalize(this.balance);
    }

    public static BigDecimal normalize(BigDecimal amount) {
        return amount.setScale(MONETARY_SCALE, RoundingMode.HALF_UP);
    }

    public void requireActive() {
        if (this.status == AccountStatus.FROZEN) {
            throw new AccountStateException("ACCOUNT_FROZEN", "Account " + accountNumber + " is frozen");
        }
        if (this.status == AccountStatus.CLOSED) {
            throw new AccountStateException("ACCOUNT_CLOSED", "Account " + accountNumber + " is closed");
        }
    }

    public void debit(BigDecimal amount) {
        requireActive();
        BigDecimal normalized = normalize(amount);
        if (this.accountType != AccountType.SYSTEM_GL && this.balance.compareTo(normalized) < 0) {
            throw new InsufficientFundsException(
                    "Insufficient funds in account " + accountNumber
                            + " (available=" + this.balance + ", requested=" + normalized + ")"
            );
        }
        this.balance = this.balance.subtract(normalized);
    }

    public void credit(BigDecimal amount) {
        requireActive();
        BigDecimal normalized = normalize(amount);
        this.balance = this.balance.add(normalized);
    }

    public void freeze() {
        if (this.accountType == AccountType.SYSTEM_GL) {
            throw new AccountStateException("SYSTEM_ACCOUNT_IMMUTABLE", "System GL account cannot be frozen");
        }
        if (this.status == AccountStatus.CLOSED) {
            throw new AccountStateException("ACCOUNT_CLOSED", "Closed account cannot be frozen");
        }
        this.status = AccountStatus.FROZEN;
    }

    public void unfreeze() {
        if (this.status != AccountStatus.FROZEN) {
            throw new AccountStateException("ACCOUNT_NOT_FROZEN", "Account " + accountNumber + " is not frozen");
        }
        this.status = AccountStatus.ACTIVE;
    }

    public void close() {
        if (this.accountType == AccountType.SYSTEM_GL) {
            throw new AccountStateException("SYSTEM_ACCOUNT_IMMUTABLE", "System GL account cannot be closed");
        }
        if (this.balance.compareTo(BigDecimal.ZERO) != 0) {
            throw new AccountStateException("NON_ZERO_BALANCE", "Account must have zero balance before closing");
        }
        this.status = AccountStatus.CLOSED;
    }

    public UUID getId() {
        return id;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public CurrencyCode getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}

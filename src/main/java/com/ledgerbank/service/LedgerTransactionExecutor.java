package com.ledgerbank.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerbank.domain.entity.Account;
import com.ledgerbank.domain.entity.BankTransaction;
import com.ledgerbank.domain.entity.LedgerEntry;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.AuditOutcome;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.TransactionStatus;
import com.ledgerbank.domain.enums.TransactionType;
import com.ledgerbank.dto.payment.DepositRequest;
import com.ledgerbank.dto.payment.TransactionResponse;
import com.ledgerbank.dto.payment.TransferRequest;
import com.ledgerbank.dto.payment.WithdrawalRequest;
import com.ledgerbank.exception.InvalidTransferException;
import com.ledgerbank.exception.ResourceNotFoundException;
import com.ledgerbank.exception.UnauthorizedOperationException;
import com.ledgerbank.repository.AccountRepository;
import com.ledgerbank.repository.BankTransactionRepository;
import com.ledgerbank.repository.LedgerEntryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class LedgerTransactionExecutor {

    private static final DateTimeFormatter REF_DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final IdempotencySlotStore idempotencySlotStore;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public LedgerTransactionExecutor(
            AccountRepository accountRepository,
            BankTransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            IdempotencySlotStore idempotencySlotStore,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.idempotencySlotStore = idempotencySlotStore;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse executeTransfer(
            UUID actorId,
            String actorUsername,
            boolean privileged,
            String idempotencyKey,
            TransferRequest request,
            UUID slotId,
            String clientIp
    ) {
        if (request.sourceAccountId().equals(request.destinationAccountId())) {
            throw new InvalidTransferException("SELF_TRANSFER_NOT_ALLOWED", "Source and destination accounts must differ");
        }

        Map<UUID, Account> locked = lockAccountsInCanonicalOrder(request.sourceAccountId(), request.destinationAccountId());
        Account source = locked.get(request.sourceAccountId());
        Account destination = locked.get(request.destinationAccountId());

        if (source.getAccountType() == AccountType.SYSTEM_GL || destination.getAccountType() == AccountType.SYSTEM_GL) {
            throw new InvalidTransferException("SYSTEM_GL_TRANSFER_FORBIDDEN", "Cannot transfer directly to or from a SYSTEM_GL account");
        }
        if (!privileged && !actorId.equals(source.getOwnerId())) {
            throw new UnauthorizedOperationException("Only the account owner or an authorized teller/admin may debit account " + source.getAccountNumber());
        }
        validateCurrencyMatch(source, destination, request.currency());

        BigDecimal amount = Account.normalize(request.amount());
        source.debit(amount);
        destination.credit(amount);
        accountRepository.saveAll(List.of(source, destination));

        TransactionResponse response = recordDoubleEntryTransaction(
                TransactionType.TRANSFER,
                source,
                destination,
                amount,
                request.currency(),
                idempotencyKey,
                request.description(),
                actorId,
                null
        );

        completeIdempotencyAndAudit(
                slotId,
                response,
                actorId,
                actorUsername,
                "TRANSFER_COMPLETED",
                clientIp
        );
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse executeDeposit(
            UUID actorId,
            String actorUsername,
            String idempotencyKey,
            DepositRequest request,
            UUID slotId,
            String clientIp
    ) {
        UUID glAccountId = request.currency().getSystemGlAccountId();
        Map<UUID, Account> locked = lockAccountsInCanonicalOrder(glAccountId, request.accountId());
        Account glAccount = locked.get(glAccountId);
        Account target = locked.get(request.accountId());

        if (target.getAccountType() == AccountType.SYSTEM_GL) {
            throw new InvalidTransferException("SYSTEM_GL_DEPOSIT_FORBIDDEN", "Cannot deposit directly into a SYSTEM_GL account");
        }
        validateCurrencyMatch(glAccount, target, request.currency());

        BigDecimal amount = Account.normalize(request.amount());
        glAccount.debit(amount);
        target.credit(amount);
        accountRepository.saveAll(List.of(glAccount, target));

        TransactionResponse response = recordDoubleEntryTransaction(
                TransactionType.DEPOSIT,
                glAccount,
                target,
                amount,
                request.currency(),
                idempotencyKey,
                request.description() != null ? request.description() : "Teller/Clearing deposit",
                actorId,
                null
        );

        completeIdempotencyAndAudit(
                slotId,
                response,
                actorId,
                actorUsername,
                "DEPOSIT_COMPLETED",
                clientIp
        );
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse executeWithdrawal(
            UUID actorId,
            String actorUsername,
            boolean privileged,
            String idempotencyKey,
            WithdrawalRequest request,
            UUID slotId,
            String clientIp
    ) {
        UUID glAccountId = request.currency().getSystemGlAccountId();
        Map<UUID, Account> locked = lockAccountsInCanonicalOrder(request.accountId(), glAccountId);
        Account source = locked.get(request.accountId());
        Account glAccount = locked.get(glAccountId);

        if (source.getAccountType() == AccountType.SYSTEM_GL) {
            throw new InvalidTransferException("SYSTEM_GL_WITHDRAWAL_FORBIDDEN", "Cannot withdraw directly from a SYSTEM_GL account");
        }
        if (!privileged && !actorId.equals(source.getOwnerId())) {
            throw new UnauthorizedOperationException("Only the account owner or an authorized teller/admin may withdraw from account " + source.getAccountNumber());
        }
        validateCurrencyMatch(source, glAccount, request.currency());

        BigDecimal amount = Account.normalize(request.amount());
        source.debit(amount);
        glAccount.credit(amount);
        accountRepository.saveAll(List.of(source, glAccount));

        TransactionResponse response = recordDoubleEntryTransaction(
                TransactionType.WITHDRAWAL,
                source,
                glAccount,
                amount,
                request.currency(),
                idempotencyKey,
                request.description() != null ? request.description() : "Account withdrawal",
                actorId,
                null
        );

        completeIdempotencyAndAudit(
                slotId,
                response,
                actorId,
                actorUsername,
                "WITHDRAWAL_COMPLETED",
                clientIp
        );
        return response;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransactionResponse executeReversal(
            UUID actorId,
            String actorUsername,
            String idempotencyKey,
            UUID originalTransactionId,
            String reason,
            UUID slotId,
            String clientIp
    ) {
        BankTransaction original = transactionRepository.findByIdForUpdate(originalTransactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found: " + originalTransactionId));

        if (original.getTransactionType() == TransactionType.REVERSAL) {
            throw new InvalidTransferException("CANNOT_REVERSE_REVERSAL", "A reversal transaction cannot itself be reversed");
        }
        if (original.getStatus() == TransactionStatus.REVERSED) {
            throw new InvalidTransferException("TRANSACTION_ALREADY_REVERSED", "Transaction " + original.getReferenceCode() + " has already been reversed");
        }

        Map<UUID, Account> locked = lockAccountsInCanonicalOrder(original.getDestinationAccountId(), original.getSourceAccountId());
        Account reversalSource = locked.get(original.getDestinationAccountId());
        Account reversalDestination = locked.get(original.getSourceAccountId());

        BigDecimal amount = original.getAmount();
        reversalSource.debit(amount);
        reversalDestination.credit(amount);
        accountRepository.saveAll(List.of(reversalSource, reversalDestination));

        String description = (reason != null && !reason.isBlank())
                ? "Reversal of " + original.getReferenceCode() + ": " + reason
                : "Reversal of " + original.getReferenceCode();

        TransactionResponse response = recordDoubleEntryTransaction(
                TransactionType.REVERSAL,
                reversalSource,
                reversalDestination,
                amount,
                original.getCurrency(),
                idempotencyKey,
                description,
                actorId,
                original.getId()
        );

        original.markReversed(response.id());
        transactionRepository.save(original);

        completeIdempotencyAndAudit(
                slotId,
                response,
                actorId,
                actorUsername,
                "TRANSACTION_REVERSED",
                clientIp
        );
        return response;
    }

    /**
     * Acquires PESSIMISTIC_WRITE row locks in strictly deterministic ascending UUID order.
     * Even under massive bidirectional contention (A->B concurrent with B->A), circular wait cannot occur.
     */
    private Map<UUID, Account> lockAccountsInCanonicalOrder(UUID firstCandidate, UUID secondCandidate) {
        if (firstCandidate.equals(secondCandidate)) {
            throw new InvalidTransferException("DUPLICATE_ACCOUNT_LOCK", "Accounts must be distinct");
        }
        UUID firstId = firstCandidate.compareTo(secondCandidate) <= 0 ? firstCandidate : secondCandidate;
        UUID secondId = firstId.equals(firstCandidate) ? secondCandidate : firstCandidate;

        Account first = accountRepository.findByIdForUpdate(firstId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + firstId));
        Account second = accountRepository.findByIdForUpdate(secondId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + secondId));

        return Map.of(firstId, first, secondId, second);
    }

    private static void validateCurrencyMatch(Account source, Account destination, CurrencyCode currency) {
        if (source.getCurrency() != currency || destination.getCurrency() != currency) {
            throw new InvalidTransferException(
                    "CURRENCY_MISMATCH",
                    "Account currencies (" + source.getCurrency() + ", " + destination.getCurrency()
                            + ") must match requested currency " + currency
            );
        }
    }

    private TransactionResponse recordDoubleEntryTransaction(
            TransactionType type,
            Account debitAccount,
            Account creditAccount,
            BigDecimal amount,
            CurrencyCode currency,
            String idempotencyKey,
            String description,
            UUID actorId,
            UUID originalTransactionId
    ) {
        String referenceCode = "TXN-" + REF_DATE.format(Instant.now()) + "-"
                + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        BankTransaction tx = transactionRepository.save(new BankTransaction(
                referenceCode,
                idempotencyKey,
                type,
                amount,
                currency,
                debitAccount.getId(),
                creditAccount.getId(),
                description,
                actorId,
                originalTransactionId
        ));

        LedgerEntry debitEntry = LedgerEntry.debit(tx.getId(), debitAccount, amount);
        LedgerEntry creditEntry = LedgerEntry.credit(tx.getId(), creditAccount, amount);
        List<LedgerEntry> savedEntries = ledgerEntryRepository.saveAll(List.of(debitEntry, creditEntry));

        return TransactionResponse.from(tx, savedEntries);
    }

    private void completeIdempotencyAndAudit(
            UUID slotId,
            TransactionResponse response,
            UUID actorId,
            String actorUsername,
            String auditAction,
            String clientIp
    ) {
        try {
            String json = objectMapper.writeValueAsString(response);
            idempotencySlotStore.markCompletedInCurrentTx(slotId, HttpStatus.CREATED.value(), json, response.id());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize transaction response", ex);
        }
        auditService.recordInCurrentTx(
                actorId,
                actorUsername,
                auditAction,
                "TRANSACTION",
                response.id().toString(),
                AuditOutcome.SUCCESS,
                response.transactionType() + " " + response.amount() + " " + response.currency()
                        + " (" + response.sourceAccountId() + " -> " + response.destinationAccountId() + ")",
                clientIp
        );
    }
}

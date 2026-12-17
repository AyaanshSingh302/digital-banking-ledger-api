package com.ledgerbank.service;

import com.ledgerbank.domain.entity.Account;
import com.ledgerbank.domain.entity.BankTransaction;
import com.ledgerbank.domain.entity.LedgerEntry;
import com.ledgerbank.dto.account.LedgerEntryResponse;
import com.ledgerbank.dto.payment.DepositRequest;
import com.ledgerbank.dto.payment.ReversalRequest;
import com.ledgerbank.dto.payment.TransactionResponse;
import com.ledgerbank.dto.payment.TransferRequest;
import com.ledgerbank.dto.payment.WithdrawalRequest;
import com.ledgerbank.exception.BankingException;
import com.ledgerbank.exception.ResourceNotFoundException;
import com.ledgerbank.repository.BankTransactionRepository;
import com.ledgerbank.repository.LedgerEntryRepository;
import com.ledgerbank.security.SecurityContextHelper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

@Service
public class PaymentLedgerService {

    private final IdempotencyService idempotencyService;
    private final LedgerTransactionExecutor transactionExecutor;
    private final SecurityContextHelper securityContextHelper;
    private final BankTransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    public PaymentLedgerService(
            IdempotencyService idempotencyService,
            LedgerTransactionExecutor transactionExecutor,
            SecurityContextHelper securityContextHelper,
            BankTransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository
    ) {
        this.idempotencyService = idempotencyService;
        this.transactionExecutor = transactionExecutor;
        this.securityContextHelper = securityContextHelper;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    public IdempotentExecutionResult transfer(
            String idempotencyKey,
            TransferRequest request,
            Authentication authentication,
            String clientIp
    ) {
        UUID actorId = securityContextHelper.getActorId(authentication);
        String username = securityContextHelper.getUsername(authentication);
        boolean privileged = securityContextHelper.hasAnyRole(authentication, "ADMIN", "TELLER");

        String canonicalPayload = String.join("|",
                "TRANSFER",
                request.sourceAccountId().toString(),
                request.destinationAccountId().toString(),
                Account.normalize(request.amount()).stripTrailingZeros().toPlainString(),
                request.currency().name(),
                request.description() == null ? "" : request.description().trim()
        );

        return executeIdempotently(
                actorId,
                "POST:/api/v1/payments/transfers",
                idempotencyKey,
                canonicalPayload,
                slotId -> transactionExecutor.executeTransfer(
                        actorId, username, privileged, idempotencyKey, request, slotId, clientIp
                )
        );
    }

    public IdempotentExecutionResult deposit(
            String idempotencyKey,
            DepositRequest request,
            Authentication authentication,
            String clientIp
    ) {
        UUID actorId = securityContextHelper.getActorId(authentication);
        String username = securityContextHelper.getUsername(authentication);

        String canonicalPayload = String.join("|",
                "DEPOSIT",
                request.accountId().toString(),
                Account.normalize(request.amount()).stripTrailingZeros().toPlainString(),
                request.currency().name(),
                request.description() == null ? "" : request.description().trim()
        );

        return executeIdempotently(
                actorId,
                "POST:/api/v1/payments/deposits",
                idempotencyKey,
                canonicalPayload,
                slotId -> transactionExecutor.executeDeposit(
                        actorId, username, idempotencyKey, request, slotId, clientIp
                )
        );
    }

    public IdempotentExecutionResult withdraw(
            String idempotencyKey,
            WithdrawalRequest request,
            Authentication authentication,
            String clientIp
    ) {
        UUID actorId = securityContextHelper.getActorId(authentication);
        String username = securityContextHelper.getUsername(authentication);
        boolean privileged = securityContextHelper.hasAnyRole(authentication, "ADMIN", "TELLER");

        String canonicalPayload = String.join("|",
                "WITHDRAWAL",
                request.accountId().toString(),
                Account.normalize(request.amount()).stripTrailingZeros().toPlainString(),
                request.currency().name(),
                request.description() == null ? "" : request.description().trim()
        );

        return executeIdempotently(
                actorId,
                "POST:/api/v1/payments/withdrawals",
                idempotencyKey,
                canonicalPayload,
                slotId -> transactionExecutor.executeWithdrawal(
                        actorId, username, privileged, idempotencyKey, request, slotId, clientIp
                )
        );
    }

    public IdempotentExecutionResult reverse(
            String idempotencyKey,
            UUID transactionId,
            ReversalRequest request,
            Authentication authentication,
            String clientIp
    ) {
        UUID actorId = securityContextHelper.getActorId(authentication);
        String username = securityContextHelper.getUsername(authentication);
        String reason = request != null && request.reason() != null ? request.reason().trim() : "";

        String canonicalPayload = String.join("|",
                "REVERSAL",
                transactionId.toString(),
                reason
        );

        return executeIdempotently(
                actorId,
                "POST:/api/v1/payments/transactions/" + transactionId + "/reverse",
                idempotencyKey,
                canonicalPayload,
                slotId -> transactionExecutor.executeReversal(
                        actorId, username, idempotencyKey, transactionId, reason, slotId, clientIp
                )
        );
    }

    @Transactional(readOnly = true)
    public TransactionResponse getTransaction(UUID transactionId) {
        BankTransaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found: " + transactionId));
        List<LedgerEntry> entries = ledgerEntryRepository.findByTransactionIdOrderByEntryTypeAsc(transactionId);
        return TransactionResponse.from(tx, entries);
    }

    private IdempotentExecutionResult executeIdempotently(
            UUID actorId,
            String endpoint,
            String idempotencyKey,
            String canonicalPayload,
            Function<UUID, TransactionResponse> executor
    ) {
        IdempotencyService.ClaimResult claim = idempotencyService.acquireOrReplay(
                actorId, endpoint, idempotencyKey, canonicalPayload
        );
        if (claim.replayed()) {
            return IdempotentExecutionResult.replayed(claim.replayedStatus(), claim.replayedBody());
        }

        try {
            TransactionResponse response = executor.apply(claim.slotId());
            return IdempotentExecutionResult.created(response);
        } catch (BankingException ex) {
            if (ex.isDeterministic()) {
                idempotencyService.recordDeterministicFailure(claim.slotId(), ex, endpoint);
            } else {
                idempotencyService.releaseSlot(claim.slotId());
            }
            throw ex;
        } catch (RuntimeException ex) {
            idempotencyService.releaseSlot(claim.slotId());
            throw ex;
        }
    }

    public record IdempotentExecutionResult(
            boolean replayed,
            int status,
            TransactionResponse body,
            String rawReplayedBody
    ) {
        public static IdempotentExecutionResult created(TransactionResponse body) {
            return new IdempotentExecutionResult(false, 201, body, null);
        }

        public static IdempotentExecutionResult replayed(int status, String rawBody) {
            return new IdempotentExecutionResult(true, status, null, rawBody);
        }
    }
}

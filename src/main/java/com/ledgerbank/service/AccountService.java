package com.ledgerbank.service;

import com.ledgerbank.domain.entity.Account;
import com.ledgerbank.domain.enums.AccountStatus;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.AuditOutcome;
import com.ledgerbank.dto.account.AccountResponse;
import com.ledgerbank.dto.account.CreateAccountRequest;
import com.ledgerbank.dto.account.LedgerEntryResponse;
import com.ledgerbank.exception.BankingException;
import com.ledgerbank.exception.ResourceNotFoundException;
import com.ledgerbank.exception.UnauthorizedOperationException;
import com.ledgerbank.repository.AccountRepository;
import com.ledgerbank.repository.LedgerEntryRepository;
import com.ledgerbank.repository.UserRepository;
import com.ledgerbank.security.SecurityContextHelper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.UUID;

@Service
public class AccountService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final UserRepository userRepository;
    private final SecurityContextHelper securityContextHelper;
    private final AuditService auditService;

    public AccountService(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            UserRepository userRepository,
            SecurityContextHelper securityContextHelper,
            AuditService auditService
    ) {
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.userRepository = userRepository;
        this.securityContextHelper = securityContextHelper;
        this.auditService = auditService;
    }

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request, Authentication authentication, String clientIp) {
        if (request.accountType() == AccountType.SYSTEM_GL) {
            throw new BankingException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_ACCOUNT_TYPE",
                    "SYSTEM_GL accounts cannot be created via public API"
            );
        }

        UUID actorId = securityContextHelper.getActorId(authentication);
        boolean privileged = securityContextHelper.hasAnyRole(authentication, "ADMIN", "TELLER");

        UUID targetOwnerId = request.ownerId() != null ? request.ownerId() : actorId;
        if (!privileged && !targetOwnerId.equals(actorId)) {
            throw new UnauthorizedOperationException("Customers may only open accounts for themselves");
        }
        if (!userRepository.existsById(targetOwnerId)) {
            throw new ResourceNotFoundException("Target owner user not found: " + targetOwnerId);
        }

        String accountNumber = generateUniqueAccountNumber();
        Account account = new Account(accountNumber, targetOwnerId, request.accountType(), request.currency());
        Account saved = accountRepository.save(account);

        auditService.recordInCurrentTx(
                actorId,
                securityContextHelper.getUsername(authentication),
                "ACCOUNT_CREATED",
                "ACCOUNT",
                saved.getId().toString(),
                AuditOutcome.SUCCESS,
                "Created " + saved.getAccountType() + " account " + saved.getAccountNumber() + " (" + saved.getCurrency() + ")",
                clientIp
        );

        return AccountResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public Page<AccountResponse> listAccounts(AccountStatus status, Authentication authentication, Pageable pageable) {
        boolean privileged = securityContextHelper.hasAnyRole(authentication, "ADMIN", "TELLER", "AUDITOR");
        if (privileged) {
            Page<Account> page = status == null
                    ? accountRepository.findByAccountTypeNot(AccountType.SYSTEM_GL, pageable)
                    : accountRepository.findByAccountTypeNotAndStatus(AccountType.SYSTEM_GL, status, pageable);
            return page.map(AccountResponse::from);
        }

        UUID actorId = securityContextHelper.getActorId(authentication);
        Page<Account> page = status == null
                ? accountRepository.findByOwnerId(actorId, pageable)
                : accountRepository.findByOwnerIdAndStatus(actorId, status, pageable);
        return page.map(AccountResponse::from);
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(UUID accountId) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public Page<LedgerEntryResponse> getAccountLedger(UUID accountId, Pageable pageable) {
        if (!accountRepository.existsById(accountId)) {
            throw new ResourceNotFoundException("Account not found: " + accountId);
        }
        return ledgerEntryRepository.findByAccountIdOrderByCreatedAtDesc(accountId, pageable)
                .map(LedgerEntryResponse::from);
    }

    @Transactional
    public AccountResponse freezeAccount(UUID accountId, Authentication authentication, String clientIp) {
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));
        account.freeze();
        Account saved = accountRepository.save(account);

        auditService.recordInCurrentTx(
                securityContextHelper.getActorId(authentication),
                securityContextHelper.getUsername(authentication),
                "ACCOUNT_FROZEN",
                "ACCOUNT",
                accountId.toString(),
                AuditOutcome.SUCCESS,
                "Account frozen",
                clientIp
        );
        return AccountResponse.from(saved);
    }

    @Transactional
    public AccountResponse unfreezeAccount(UUID accountId, Authentication authentication, String clientIp) {
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));
        account.unfreeze();
        Account saved = accountRepository.save(account);

        auditService.recordInCurrentTx(
                securityContextHelper.getActorId(authentication),
                securityContextHelper.getUsername(authentication),
                "ACCOUNT_UNFROZEN",
                "ACCOUNT",
                accountId.toString(),
                AuditOutcome.SUCCESS,
                "Account unfrozen",
                clientIp
        );
        return AccountResponse.from(saved);
    }

    @Transactional
    public AccountResponse closeAccount(UUID accountId, Authentication authentication, String clientIp) {
        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));
        account.close();
        Account saved = accountRepository.save(account);

        auditService.recordInCurrentTx(
                securityContextHelper.getActorId(authentication),
                securityContextHelper.getUsername(authentication),
                "ACCOUNT_CLOSED",
                "ACCOUNT",
                accountId.toString(),
                AuditOutcome.SUCCESS,
                "Account closed",
                clientIp
        );
        return AccountResponse.from(saved);
    }

    private String generateUniqueAccountNumber() {
        for (int attempt = 0; attempt < 10; attempt++) {
            long digits = 1000_0000_0000L + (Math.abs(RANDOM.nextLong()) % 9000_0000_0000L);
            String candidate = "LB" + digits;
            if (!accountRepository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Failed to generate unique account number");
    }
}

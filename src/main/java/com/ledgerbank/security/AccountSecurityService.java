package com.ledgerbank.security;

import com.ledgerbank.domain.entity.Account;
import com.ledgerbank.domain.entity.BankTransaction;
import com.ledgerbank.repository.AccountRepository;
import com.ledgerbank.repository.BankTransactionRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component("accountSecurity")
public class AccountSecurityService {

    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;
    private final SecurityContextHelper securityContextHelper;

    public AccountSecurityService(
            AccountRepository accountRepository,
            BankTransactionRepository transactionRepository,
            SecurityContextHelper securityContextHelper
    ) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.securityContextHelper = securityContextHelper;
    }

    public boolean canViewAccount(UUID accountId, Authentication authentication) {
        if (securityContextHelper.hasAnyRole(authentication, "ADMIN", "TELLER", "AUDITOR")) {
            return true;
        }
        Optional<Account> accountOpt = accountRepository.findById(accountId);
        if (accountOpt.isEmpty()) {
            // Allow service layer to emit a clean 404 without leaking access rules
            return true;
        }
        UUID actorId = securityContextHelper.getActorId(authentication);
        return actorId.equals(accountOpt.get().getOwnerId());
    }

    public boolean canManageAccount(UUID accountId, Authentication authentication) {
        if (securityContextHelper.hasAnyRole(authentication, "ADMIN", "TELLER")) {
            return true;
        }
        Optional<Account> accountOpt = accountRepository.findById(accountId);
        if (accountOpt.isEmpty()) {
            return true;
        }
        UUID actorId = securityContextHelper.getActorId(authentication);
        return actorId.equals(accountOpt.get().getOwnerId());
    }

    public boolean canViewTransaction(UUID transactionId, Authentication authentication) {
        if (securityContextHelper.hasAnyRole(authentication, "ADMIN", "TELLER", "AUDITOR")) {
            return true;
        }
        Optional<BankTransaction> txOpt = transactionRepository.findById(transactionId);
        if (txOpt.isEmpty()) {
            return true;
        }
        UUID actorId = securityContextHelper.getActorId(authentication);
        BankTransaction tx = txOpt.get();
        return isOwnedBy(tx.getSourceAccountId(), actorId) || isOwnedBy(tx.getDestinationAccountId(), actorId);
    }

    private boolean isOwnedBy(UUID accountId, UUID actorId) {
        return accountRepository.findById(accountId)
                .map(Account::getOwnerId)
                .map(actorId::equals)
                .orElse(false);
    }
}

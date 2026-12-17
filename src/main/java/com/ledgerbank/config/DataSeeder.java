package com.ledgerbank.config;

import com.ledgerbank.domain.entity.Account;
import com.ledgerbank.domain.entity.BankTransaction;
import com.ledgerbank.domain.entity.LedgerEntry;
import com.ledgerbank.domain.entity.User;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.domain.enums.TransactionType;
import com.ledgerbank.repository.AccountRepository;
import com.ledgerbank.repository.BankTransactionRepository;
import com.ledgerbank.repository.LedgerEntryRepository;
import com.ledgerbank.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final UserRepository userRepository;
    private final AccountRepository accountRepository;
    private final BankTransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final PasswordEncoder passwordEncoder;

    public DataSeeder(
            UserRepository userRepository,
            AccountRepository accountRepository,
            BankTransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userRepository.existsByUsername("admin")) {
            return;
        }

        User admin = userRepository.save(new User("admin", "admin@ledgerbank.local", passwordEncoder.encode("Admin1234!"), "System Administrator", Role.ROLE_ADMIN));
        User teller = userRepository.save(new User("teller", "teller@ledgerbank.local", passwordEncoder.encode("Teller1234!"), "Bank Teller", Role.ROLE_TELLER));
        userRepository.save(new User("auditor", "auditor@ledgerbank.local", passwordEncoder.encode("Auditor1234!"), "Ledger Auditor", Role.ROLE_AUDITOR));
        User alice = userRepository.save(new User("alice", "alice@ledgerbank.local", passwordEncoder.encode("Alice1234!"), "Alice Vance", Role.ROLE_CUSTOMER));
        User bob = userRepository.save(new User("bob", "bob@ledgerbank.local", passwordEncoder.encode("Bob1234!"), "Bob Sterling", Role.ROLE_CUSTOMER));

        Account aliceChecking = accountRepository.save(new Account("LB100000000101", alice.getId(), AccountType.CHECKING, CurrencyCode.USD));
        Account bobChecking = accountRepository.save(new Account("LB100000000201", bob.getId(), AccountType.CHECKING, CurrencyCode.USD));

        seedOpeningDeposit(teller.getId(), aliceChecking, new BigDecimal("5000.00"), "SEED-ALICE-USD");
        seedOpeningDeposit(teller.getId(), bobChecking, new BigDecimal("2500.00"), "SEED-BOB-USD");

        log.info("Seeded development banking users (admin, teller, auditor, alice, bob) and funded accounts (adminId={})", admin.getId());
    }

    private void seedOpeningDeposit(UUID actorId, Account target, BigDecimal amount, String ref) {
        Account gl = accountRepository.findByIdForUpdate(CurrencyCode.USD.getSystemGlAccountId())
                .orElseThrow();
        BigDecimal normalized = Account.normalize(amount);
        gl.debit(normalized);
        target.credit(normalized);
        accountRepository.saveAll(List.of(gl, target));

        BankTransaction tx = transactionRepository.save(new BankTransaction(
                ref,
                null,
                TransactionType.DEPOSIT,
                normalized,
                CurrencyCode.USD,
                gl.getId(),
                target.getId(),
                "Initial development account funding",
                actorId,
                null
        ));
        ledgerEntryRepository.saveAll(List.of(
                LedgerEntry.debit(tx.getId(), gl, normalized),
                LedgerEntry.credit(tx.getId(), target, normalized)
        ));
    }
}

package com.ledgerbank.unit;

import com.ledgerbank.domain.entity.Account;
import com.ledgerbank.domain.enums.AccountStatus;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.exception.AccountStateException;
import com.ledgerbank.exception.InsufficientFundsException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountDomainUnitTest {

    @Test
    void creditAndDebitMaintainNormalizedMonetaryPrecision() {
        Account account = new Account("LB100000000001", UUID.randomUUID(), AccountType.CHECKING, CurrencyCode.USD);
        account.credit(new BigDecimal("250.50"));
        account.debit(new BigDecimal("100.25"));

        assertThat(account.getBalance()).isEqualByComparingTo("150.2500");
        assertThat(account.getBalance().scale()).isEqualTo(4);
    }

    @Test
    void debitThrowsInsufficientFundsWhenBalanceTooLow() {
        Account account = new Account("LB100000000002", UUID.randomUUID(), AccountType.SAVINGS, CurrencyCode.EUR);
        account.credit(new BigDecimal("50.00"));

        assertThatThrownBy(() -> account.debit(new BigDecimal("50.01")))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessageContaining("Insufficient funds");
        assertThat(account.getBalance()).isEqualByComparingTo("50.0000");
    }

    @Test
    void systemGlAccountMayCarryNegativeClearingBalance() {
        Account gl = new Account("GL-CLEARING-USD", null, AccountType.SYSTEM_GL, CurrencyCode.USD);
        gl.debit(new BigDecimal("1000.00"));

        assertThat(gl.getBalance()).isEqualByComparingTo("-1000.0000");
    }

    @Test
    void frozenAccountRejectsBothDebitsAndCredits() {
        Account account = new Account("LB100000000003", UUID.randomUUID(), AccountType.CHECKING, CurrencyCode.GBP);
        account.credit(new BigDecimal("100.00"));
        account.freeze();

        assertThat(account.getStatus()).isEqualTo(AccountStatus.FROZEN);
        assertThatThrownBy(() -> account.debit(new BigDecimal("10.00")))
                .isInstanceOf(AccountStateException.class);
        assertThatThrownBy(() -> account.credit(new BigDecimal("10.00")))
                .isInstanceOf(AccountStateException.class);

        account.unfreeze();
        account.debit(new BigDecimal("10.00"));
        assertThat(account.getBalance()).isEqualByComparingTo("90.0000");
    }

    @Test
    void closeRequiresZeroBalance() {
        Account account = new Account("LB100000000004", UUID.randomUUID(), AccountType.CHECKING, CurrencyCode.USD);
        account.credit(new BigDecimal("1.00"));

        assertThatThrownBy(account::close)
                .isInstanceOf(AccountStateException.class)
                .hasMessageContaining("zero balance");

        account.debit(new BigDecimal("1.00"));
        account.close();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
    }
}

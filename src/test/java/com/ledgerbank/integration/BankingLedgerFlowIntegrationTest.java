package com.ledgerbank.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.dto.payment.ReversalRequest;
import com.ledgerbank.dto.payment.TransferRequest;
import com.ledgerbank.dto.payment.WithdrawalRequest;
import com.ledgerbank.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BankingLedgerFlowIntegrationTest extends IntegrationTestBase {

    @Test
    void fullDoubleEntryLifecycleTransferReversalFreezeCloseAndReconcile() throws Exception {
        UserSession alice = createUserAndLogin("flow_alice", Role.ROLE_CUSTOMER);
        UserSession bob = createUserAndLogin("flow_bob", Role.ROLE_CUSTOMER);
        UserSession teller = createUserAndLogin("flow_teller", Role.ROLE_TELLER);
        UserSession auditor = createUserAndLogin("flow_auditor", Role.ROLE_AUDITOR);

        UUID aliceUsd = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID bobUsd = createAccount(bob.accessToken(), AccountType.SAVINGS, CurrencyCode.USD);
        UUID bobEur = createAccount(bob.accessToken(), AccountType.CHECKING, CurrencyCode.EUR);

        depositFunds(teller.accessToken(), aliceUsd, new BigDecimal("1000.00"), CurrencyCode.USD);

        // Currency mismatch rejected
        TransferRequest currencyMismatch = new TransferRequest(
                aliceUsd, bobEur, new BigDecimal("100.00"), CurrencyCode.USD, "FX mismatch"
        );
        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", "fx-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(currencyMismatch)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("CURRENCY_MISMATCH"));

        // Self-transfer rejected
        TransferRequest selfTransfer = new TransferRequest(
                aliceUsd, aliceUsd, new BigDecimal("10.00"), CurrencyCode.USD, "Self"
        );
        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", "self-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(selfTransfer)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("SELF_TRANSFER_NOT_ALLOWED"));

        // Valid transfer Alice -> Bob ($300)
        TransferRequest transfer = new TransferRequest(
                aliceUsd, bobUsd, new BigDecimal("300.00"), CurrencyCode.USD, "Rent payment"
        );
        MvcResult txResult = mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", "tx-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(transfer)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andReturn();

        UUID txId = UUID.fromString(objectMapper.readTree(txResult.getResponse().getContentAsString()).get("id").asText());

        // Freeze Bob's account -> transfer into frozen account fails
        mockMvc.perform(post("/api/v1/accounts/" + bobUsd + "/freeze")
                        .header("Authorization", "Bearer " + teller.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        TransferRequest toFrozen = new TransferRequest(
                aliceUsd, bobUsd, new BigDecimal("50.00"), CurrencyCode.USD, "To frozen"
        );
        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", "frozen-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(toFrozen)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_FROZEN"));

        // Unfreeze Bob's account and reverse the $300 transfer
        mockMvc.perform(post("/api/v1/accounts/" + bobUsd + "/unfreeze")
                        .header("Authorization", "Bearer " + teller.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/payments/transactions/" + txId + "/reverse")
                        .header("Authorization", "Bearer " + teller.accessToken())
                        .header("Idempotency-Key", "rev-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReversalRequest("Customer dispute"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transactionType").value("REVERSAL"))
                .andExpect(jsonPath("$.originalTransactionId").value(txId.toString()));

        // Double-reversal blocked
        mockMvc.perform(post("/api/v1/payments/transactions/" + txId + "/reverse")
                        .header("Authorization", "Bearer " + teller.accessToken())
                        .header("Idempotency-Key", "rev2-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReversalRequest("Duplicate reversal"))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("TRANSACTION_ALREADY_REVERSED"));

        // Alice withdraws remaining $1000 and closes account
        mockMvc.perform(post("/api/v1/accounts/" + aliceUsd + "/close")
                        .header("Authorization", "Bearer " + alice.accessToken()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("NON_ZERO_BALANCE"));

        WithdrawalRequest withdrawAll = new WithdrawalRequest(aliceUsd, new BigDecimal("1000.00"), CurrencyCode.USD, "Closeout");
        mockMvc.perform(post("/api/v1/payments/withdrawals")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", "wd-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(withdrawAll)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/accounts/" + aliceUsd + "/close")
                        .header("Authorization", "Bearer " + alice.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        // Check ledger entries for Alice (deposit +1000, transfer -300, reversal +300, withdrawal -1000 => 4 entries)
        JsonNode ledgerPage = objectMapper.readTree(mockMvc.perform(get("/api/v1/accounts/" + aliceUsd + "/ledger")
                        .header("Authorization", "Bearer " + alice.accessToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(ledgerPage.get("totalElements").asLong()).isEqualTo(4L);

        // Global reconciliation must remain strictly balanced
        mockMvc.perform(get("/api/v1/audit/reconcile")
                        .header("Authorization", "Bearer " + auditor.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanced").value(true))
                .andExpect(jsonPath("$.unbalancedTransactionCount").value(0))
                .andExpect(jsonPath("$.mismatchedAccountIds").isEmpty());
    }
}

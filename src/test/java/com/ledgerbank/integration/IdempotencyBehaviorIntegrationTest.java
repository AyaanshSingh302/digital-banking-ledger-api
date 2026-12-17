package com.ledgerbank.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.dto.payment.TransferRequest;
import com.ledgerbank.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IdempotencyBehaviorIntegrationTest extends IntegrationTestBase {

    @Test
    void missingIdempotencyKeyReturns400() throws Exception {
        UserSession alice = createUserAndLogin("idem_miss", Role.ROLE_CUSTOMER);
        UUID acc1 = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID acc2 = createAccount(alice.accessToken(), AccountType.SAVINGS, CurrencyCode.USD);

        TransferRequest req = new TransferRequest(acc1, acc2, new BigDecimal("10.00"), CurrencyCode.USD, "No key");
        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MISSING_IDEMPOTENCY_KEY"));
    }

    @Test
    void duplicateKeyReplaysOriginalResponseWithoutDoubleDebitAndRejectsPayloadMismatch() throws Exception {
        UserSession alice = createUserAndLogin("idem_a", Role.ROLE_CUSTOMER);
        UserSession bob = createUserAndLogin("idem_b", Role.ROLE_CUSTOMER);
        UserSession teller = createUserAndLogin("idem_t", Role.ROLE_TELLER);

        UUID aliceAcc = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID bobAcc = createAccount(bob.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        depositFunds(teller.accessToken(), aliceAcc, new BigDecimal("500.00"), CurrencyCode.USD);

        String key = "pay-" + uniqueSuffix();
        TransferRequest req = new TransferRequest(aliceAcc, bobAcc, new BigDecimal("125.00"), CurrencyCode.USD, "Invoice #42");

        MvcResult first = mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotency-Replayed", "false"))
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(first.getResponse().getContentAsString());

        // Same key + normalized equivalent amount (125 vs 125.00) -> replays exact response
        TransferRequest equivalentReq = new TransferRequest(
                aliceAcc, bobAcc, new BigDecimal("125"), CurrencyCode.USD, "Invoice #42"
        );
        MvcResult replay = mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(equivalentReq)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotency-Replayed", "true"))
                .andReturn();

        JsonNode replayJson = objectMapper.readTree(replay.getResponse().getContentAsString());
        assertThat(replayJson.get("id").asText()).isEqualTo(firstJson.get("id").asText());
        assertThat(replayJson.get("referenceCode").asText()).isEqualTo(firstJson.get("referenceCode").asText());

        // Same key + DIFFERENT amount -> 422 payload mismatch
        TransferRequest tamperedReq = new TransferRequest(
                aliceAcc, bobAcc, new BigDecimal("126.00"), CurrencyCode.USD, "Invoice #42"
        );
        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tamperedReq)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));

        // Different actor using the SAME key string is isolated in its own scope
        depositFunds(teller.accessToken(), bobAcc, new BigDecimal("200.00"), CurrencyCode.USD);
        TransferRequest bobTransfer = new TransferRequest(bobAcc, aliceAcc, new BigDecimal("25.00"), CurrencyCode.USD, "Refund");
        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + bob.accessToken())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(bobTransfer)))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotency-Replayed", "false"));

        // Verify Alice balance = 500 - 125 + 25 = 400
        JsonNode aliceState = objectMapper.readTree(mockMvc.perform(get("/api/v1/accounts/" + aliceAcc)
                        .header("Authorization", "Bearer " + alice.accessToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(new BigDecimal(aliceState.get("balance").asText())).isEqualByComparingTo("400.0000");
    }

    @Test
    void deterministicBusinessFailureIsReplayedIdempotently() throws Exception {
        UserSession alice = createUserAndLogin("idem_fail", Role.ROLE_CUSTOMER);
        UserSession bob = createUserAndLogin("idem_fail_b", Role.ROLE_CUSTOMER);
        UUID aliceAcc = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID bobAcc = createAccount(bob.accessToken(), AccountType.CHECKING, CurrencyCode.USD);

        String key = "fail-" + uniqueSuffix();
        TransferRequest overdraft = new TransferRequest(aliceAcc, bobAcc, new BigDecimal("50.00"), CurrencyCode.USD, "Empty");

        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overdraft)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_FUNDS"));

        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + alice.accessToken())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overdraft)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(header().string("X-Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_FUNDS"));
    }
}

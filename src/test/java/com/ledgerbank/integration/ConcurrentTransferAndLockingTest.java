package com.ledgerbank.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.dto.audit.ReconciliationReportResponse;
import com.ledgerbank.dto.payment.TransferRequest;
import com.ledgerbank.service.ReconciliationService;
import com.ledgerbank.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConcurrentTransferAndLockingTest extends IntegrationTestBase {

    @Autowired
    private ReconciliationService reconciliationService;

    @Test
    void concurrentTransfersPreventDoubleSpendAndLostUpdates() throws Exception {
        UserSession alice = createUserAndLogin("conc_alice", Role.ROLE_CUSTOMER);
        UserSession bob = createUserAndLogin("conc_bob", Role.ROLE_CUSTOMER);
        UserSession teller = createUserAndLogin("conc_teller", Role.ROLE_TELLER);

        UUID aliceAcc = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID bobAcc = createAccount(bob.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        depositFunds(teller.accessToken(), aliceAcc, new BigDecimal("1000.00"), CurrencyCode.USD);

        int threads = 16;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger insufficientFunds = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int index = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);

                TransferRequest req = new TransferRequest(
                        aliceAcc, bobAcc, new BigDecimal("100.00"), CurrencyCode.USD, "Concurrent #" + index
                );
                MvcResult res = mockMvc.perform(post("/api/v1/payments/transfers")
                                .header("Authorization", "Bearer " + alice.accessToken())
                                .header("Idempotency-Key", "conc-race-" + index + "-" + UUID.randomUUID())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                        .andReturn();

                int code = res.getResponse().getStatus();
                if (code == 201) {
                    succeeded.incrementAndGet();
                } else if (code == 422) {
                    insufficientFunds.incrementAndGet();
                } else {
                    throw new AssertionError("Unexpected HTTP status " + code + ": " + res.getResponse().getContentAsString());
                }
                return null;
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(succeeded.get()).isEqualTo(10);
        assertThat(insufficientFunds.get()).isEqualTo(6);
        assertThat(getBalance(alice.accessToken(), aliceAcc)).isEqualByComparingTo("0.0000");
        assertThat(getBalance(bob.accessToken(), bobAcc)).isEqualByComparingTo("1000.0000");

        ReconciliationReportResponse report = reconciliationService.reconcile();
        assertThat(report.balanced()).isTrue();
        assertThat(report.netSystemSum()).isEqualByComparingTo("0.0000");
        assertThat(report.unbalancedTransactionCount()).isZero();
        assertThat(report.mismatchedAccountIds()).isEmpty();
    }

    @Test
    void bidirectionalConcurrentTransfersNeverDeadlock() throws Exception {
        UserSession alice = createUserAndLogin("bidir_a", Role.ROLE_CUSTOMER);
        UserSession bob = createUserAndLogin("bidir_b", Role.ROLE_CUSTOMER);
        UserSession teller = createUserAndLogin("bidir_t", Role.ROLE_TELLER);

        UUID accA = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID accB = createAccount(bob.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        depositFunds(teller.accessToken(), accA, new BigDecimal("1000.00"), CurrencyCode.USD);
        depositFunds(teller.accessToken(), accB, new BigDecimal("1000.00"), CurrencyCode.USD);

        int threads = 20;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final boolean aToB = (i % 2 == 0);
            final int index = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);

                String token = aToB ? alice.accessToken() : bob.accessToken();
                UUID source = aToB ? accA : accB;
                UUID dest = aToB ? accB : accA;

                TransferRequest req = new TransferRequest(
                        source, dest, new BigDecimal("10.00"), CurrencyCode.USD, "Bidir #" + index
                );
                mockMvc.perform(post("/api/v1/payments/transfers")
                                .header("Authorization", "Bearer " + token)
                                .header("Idempotency-Key", "bidir-" + index + "-" + UUID.randomUUID())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                        .andExpect(status().isCreated());
                return null;
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(getBalance(alice.accessToken(), accA)).isEqualByComparingTo("1000.0000");
        assertThat(getBalance(bob.accessToken(), accB)).isEqualByComparingTo("1000.0000");
        assertThat(reconciliationService.reconcile().balanced()).isTrue();
    }

    @Test
    void concurrentBurstWithSameIdempotencyKeyExecutesExactlyOnce() throws Exception {
        UserSession alice = createUserAndLogin("burst_a", Role.ROLE_CUSTOMER);
        UserSession bob = createUserAndLogin("burst_b", Role.ROLE_CUSTOMER);
        UserSession teller = createUserAndLogin("burst_t", Role.ROLE_TELLER);

        UUID aliceAcc = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID bobAcc = createAccount(bob.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        depositFunds(teller.accessToken(), aliceAcc, new BigDecimal("500.00"), CurrencyCode.USD);

        int threads = 10;
        String sharedKey = "burst-shared-" + UUID.randomUUID();
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<String>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);

                TransferRequest req = new TransferRequest(
                        aliceAcc, bobAcc, new BigDecimal("150.00"), CurrencyCode.USD, "Idempotent burst"
                );
                MvcResult res = mockMvc.perform(post("/api/v1/payments/transfers")
                                .header("Authorization", "Bearer " + alice.accessToken())
                                .header("Idempotency-Key", sharedKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                        .andExpect(status().isCreated())
                        .andReturn();

                JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
                return json.get("id").asText();
            }));
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        Set<String> returnedTxIds = new HashSet<>();
        for (Future<String> f : futures) {
            returnedTxIds.add(f.get(30, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(returnedTxIds).hasSize(1);
        assertThat(getBalance(alice.accessToken(), aliceAcc)).isEqualByComparingTo("350.0000");
        assertThat(getBalance(bob.accessToken(), bobAcc)).isEqualByComparingTo("150.0000");
        assertThat(reconciliationService.reconcile().balanced()).isTrue();
    }

    private BigDecimal getBalance(String token, UUID accountId) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/accounts/" + accountId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return new BigDecimal(objectMapper.readTree(res.getResponse().getContentAsString()).get("balance").asText());
    }
}

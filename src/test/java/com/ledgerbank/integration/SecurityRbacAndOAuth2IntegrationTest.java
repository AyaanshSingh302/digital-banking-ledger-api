package com.ledgerbank.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.dto.audit.UpdateUserLockRequest;
import com.ledgerbank.dto.audit.UpdateUserRoleRequest;
import com.ledgerbank.dto.auth.RegisterRequest;
import com.ledgerbank.dto.auth.RevokeTokenRequest;
import com.ledgerbank.dto.auth.TokenRequest;
import com.ledgerbank.dto.payment.DepositRequest;
import com.ledgerbank.dto.payment.TransferRequest;
import com.ledgerbank.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityRbacAndOAuth2IntegrationTest extends IntegrationTestBase {

    @Test
    void wellKnownEndpointsExposeJwksAndOAuth2Metadata() throws Exception {
        mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].kid").isNotEmpty());

        mockMvc.perform(get("/.well-known/oauth-authorization-server"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token_endpoint").value("/api/v1/auth/token"))
                .andExpect(jsonPath("$.jwks_uri").value("/.well-known/jwks.json"));
    }

    @Test
    void registrationAlwaysAssignsCustomerRoleAndRejectsDuplicates() throws Exception {
        String username = "cust_" + uniqueSuffix();
        RegisterRequest request = new RegisterRequest(username, username + "@example.com", "Secret123!", "Jane Doe");

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("ROLE_CUSTOMER"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("USERNAME_TAKEN"));
    }

    @Test
    void refreshTokenRotationAndReuseDetectionRevokesFamily() throws Exception {
        UserSession customer = createUserAndLogin("rot", Role.ROLE_CUSTOMER);

        TokenRequest refreshReq = new TokenRequest(
                "refresh_token", null, null, customer.refreshToken(), null, null, null
        );
        MvcResult firstRotate = mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(refreshReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        String secondRefreshToken = objectMapper.readTree(firstRotate.getResponse().getContentAsString())
                .get("refreshToken").asText();
        assertThat(secondRefreshToken).isNotEqualTo(customer.refreshToken());

        // Reusing the already-rotated original refresh token must fail and revoke the whole family
        mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(refreshReq)))
                .andExpect(status().isUnauthorized());

        // Even the newer descendant refresh token in the compromised family is now revoked
        TokenRequest compromisedDescendantReq = new TokenRequest(
                "refresh_token", null, null, secondRefreshToken, null, null, null
        );
        mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(compromisedDescendantReq)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void revokedJwtAccessTokenIsRejectedImmediately() throws Exception {
        UserSession customer = createUserAndLogin("rev", Role.ROLE_CUSTOMER);

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + customer.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/revoke")
                        .header("Authorization", "Bearer " + customer.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RevokeTokenRequest(customer.refreshToken()))))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + customer.accessToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
    }

    @Test
    void clientCredentialsGrantIssuesClearingServiceToken() throws Exception {
        TokenRequest clientCreds = new TokenRequest(
                "client_credentials",
                null,
                null,
                null,
                "clearing-settlement-svc",
                "clearing-dev-secret-change-in-prod",
                null
        );
        MvcResult result = mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(clientCreds)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("ROLE_TELLER"))
                .andReturn();

        String serviceToken = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("accessToken").asText();

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + serviceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenUse").value("client_credentials"));
    }

    @Test
    void rbacAndResourceOwnershipMatrixIsStrictlyEnforced() throws Exception {
        UserSession alice = createUserAndLogin("alice", Role.ROLE_CUSTOMER);
        UserSession bob = createUserAndLogin("bob", Role.ROLE_CUSTOMER);
        UserSession teller = createUserAndLogin("teller", Role.ROLE_TELLER);
        UserSession auditor = createUserAndLogin("auditor", Role.ROLE_AUDITOR);
        UserSession admin = createUserAndLogin("admin", Role.ROLE_ADMIN);

        UUID aliceAccount = createAccount(alice.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        UUID bobAccount = createAccount(bob.accessToken(), AccountType.CHECKING, CurrencyCode.USD);
        depositFunds(teller.accessToken(), aliceAccount, new BigDecimal("500.00"), CurrencyCode.USD);

        // Unauthenticated requests are rejected with 401
        mockMvc.perform(get("/api/v1/accounts"))
                .andExpect(status().isUnauthorized());

        // Customer cannot access another customer's account or ledger
        mockMvc.perform(get("/api/v1/accounts/" + aliceAccount)
                        .header("Authorization", "Bearer " + bob.accessToken()))
                .andExpect(status().isForbidden());

        // Customer cannot debit another customer's account via transfer
        TransferRequest stealAttempt = new TransferRequest(
                aliceAccount, bobAccount, new BigDecimal("50.00"), CurrencyCode.USD, "Unauthorized"
        );
        mockMvc.perform(post("/api/v1/payments/transfers")
                        .header("Authorization", "Bearer " + bob.accessToken())
                        .header("Idempotency-Key", "steal-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(stealAttempt)))
                .andExpect(status().isForbidden());

        // Customer cannot perform teller deposits, freezes, audit, or admin endpoints
        DepositRequest selfMint = new DepositRequest(bobAccount, new BigDecimal("1000.00"), CurrencyCode.USD, "Self mint");
        mockMvc.perform(post("/api/v1/payments/deposits")
                        .header("Authorization", "Bearer " + bob.accessToken())
                        .header("Idempotency-Key", "mint-" + uniqueSuffix())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(selfMint)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/accounts/" + aliceAccount + "/freeze")
                        .header("Authorization", "Bearer " + alice.accessToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/audit/reconcile")
                        .header("Authorization", "Bearer " + teller.accessToken()))
                .andExpect(status().isForbidden());

        // Auditor can read audit endpoints, cannot perform deposits or freeze
        mockMvc.perform(get("/api/v1/audit/reconcile")
                        .header("Authorization", "Bearer " + auditor.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanced").value(true));

        mockMvc.perform(post("/api/v1/accounts/" + aliceAccount + "/freeze")
                        .header("Authorization", "Bearer " + auditor.accessToken()))
                .andExpect(status().isForbidden());

        // Admin can assign roles, lock user, and read audit logs
        mockMvc.perform(patch("/api/v1/admin/users/" + bob.userId() + "/role")
                        .header("Authorization", "Bearer " + admin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateUserRoleRequest(Role.ROLE_AUDITOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ROLE_AUDITOR"));

        mockMvc.perform(patch("/api/v1/admin/users/" + bob.userId() + "/lock")
                        .header("Authorization", "Bearer " + admin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateUserLockRequest(true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.locked").value(true));

        // Locked user cannot log in
        TokenRequest lockedLogin = new TokenRequest("password", bob.username(), bob.password(), null, null, null, null);
        mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(lockedLogin)))
                .andExpect(status().isUnauthorized());

        JsonNode logs = objectMapper.readTree(mockMvc.perform(get("/api/v1/audit/logs")
                        .header("Authorization", "Bearer " + auditor.accessToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(logs.get("totalElements").asLong()).isGreaterThan(0);
    }
}

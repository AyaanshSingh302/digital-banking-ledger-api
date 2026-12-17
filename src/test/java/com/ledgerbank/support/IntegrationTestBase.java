package com.ledgerbank.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ledgerbank.domain.entity.User;
import com.ledgerbank.domain.enums.AccountType;
import com.ledgerbank.domain.enums.CurrencyCode;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.dto.account.CreateAccountRequest;
import com.ledgerbank.dto.auth.RegisterRequest;
import com.ledgerbank.dto.auth.TokenRequest;
import com.ledgerbank.dto.payment.DepositRequest;
import com.ledgerbank.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected UserRepository userRepository;

    protected String uniqueSuffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    protected UserSession createUserAndLogin(String prefix, Role role) throws Exception {
        String suffix = uniqueSuffix();
        String username = (prefix + "_" + suffix).toLowerCase();
        String email = username + "@ledgerbank.test";
        String password = "StrongPass123!";

        RegisterRequest registerReq = new RegisterRequest(username, email, password, "Test " + prefix);
        MvcResult regResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerReq)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode regJson = objectMapper.readTree(regResult.getResponse().getContentAsString());
        UUID userId = UUID.fromString(regJson.get("id").asText());

        if (role != Role.ROLE_CUSTOMER) {
            User user = userRepository.findById(userId).orElseThrow();
            user.setRole(role);
            userRepository.save(user);
        }

        TokenRequest tokenReq = new TokenRequest("password", username, password, null, null, null, null);
        MvcResult tokenResult = mockMvc.perform(post("/api/v1/auth/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(tokenReq)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode tokenJson = objectMapper.readTree(tokenResult.getResponse().getContentAsString());
        return new UserSession(
                userId,
                username,
                password,
                tokenJson.get("accessToken").asText(),
                tokenJson.get("refreshToken").asText()
        );
    }

    protected UUID createAccount(String bearerToken, AccountType type, CurrencyCode currency) throws Exception {
        CreateAccountRequest req = new CreateAccountRequest(type, currency, null);
        MvcResult result = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + bearerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }

    protected void depositFunds(String tellerToken, UUID accountId, BigDecimal amount, CurrencyCode currency) throws Exception {
        DepositRequest req = new DepositRequest(accountId, amount, currency, "Test funding");
        mockMvc.perform(post("/api/v1/payments/deposits")
                        .header("Authorization", "Bearer " + tellerToken)
                        .header("Idempotency-Key", "seed-dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());
    }

    public record UserSession(
            UUID userId,
            String username,
            String password,
            String accessToken,
            String refreshToken
    ) {
    }
}

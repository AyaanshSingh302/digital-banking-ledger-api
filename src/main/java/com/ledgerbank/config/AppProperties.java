package com.ledgerbank.config;

import com.ledgerbank.domain.enums.Role;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private final Security security = new Security();
    private final Idempotency idempotency = new Idempotency();
    private final Locking locking = new Locking();
    private final Seed seed = new Seed();

    public Security getSecurity() {
        return security;
    }

    public Idempotency getIdempotency() {
        return idempotency;
    }

    public Locking getLocking() {
        return locking;
    }

    public Seed getSeed() {
        return seed;
    }

    public static class Security {
        private final Jwt jwt = new Jwt();
        private final OAuth2Clients oauth2Clients = new OAuth2Clients();

        public Jwt getJwt() {
            return jwt;
        }

        public OAuth2Clients getOauth2Clients() {
            return oauth2Clients;
        }
    }

    public static class Jwt {
        private String issuer = "https://auth.ledgerbank.local";
        private long accessTokenTtlSeconds = 900;
        private long refreshTokenTtlSeconds = 604800;
        private String publicKeyPem = "";
        private String privateKeyPem = "";

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public long getAccessTokenTtlSeconds() {
            return accessTokenTtlSeconds;
        }

        public void setAccessTokenTtlSeconds(long accessTokenTtlSeconds) {
            this.accessTokenTtlSeconds = accessTokenTtlSeconds;
        }

        public long getRefreshTokenTtlSeconds() {
            return refreshTokenTtlSeconds;
        }

        public void setRefreshTokenTtlSeconds(long refreshTokenTtlSeconds) {
            this.refreshTokenTtlSeconds = refreshTokenTtlSeconds;
        }

        public String getPublicKeyPem() {
            return publicKeyPem;
        }

        public void setPublicKeyPem(String publicKeyPem) {
            this.publicKeyPem = publicKeyPem;
        }

        public String getPrivateKeyPem() {
            return privateKeyPem;
        }

        public void setPrivateKeyPem(String privateKeyPem) {
            this.privateKeyPem = privateKeyPem;
        }
    }

    public static class OAuth2Clients {
        private final ClearingService clearingService = new ClearingService();

        public ClearingService getClearingService() {
            return clearingService;
        }
    }

    public static class ClearingService {
        private String clientId = "clearing-settlement-svc";
        private String clientSecret = "clearing-dev-secret-change-in-prod";
        private List<String> scopes = List.of("ledger:write", "accounts:read");
        private Role role = Role.ROLE_TELLER;

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getClientSecret() {
            return clientSecret;
        }

        public void setClientSecret(String clientSecret) {
            this.clientSecret = clientSecret;
        }

        public List<String> getScopes() {
            return scopes;
        }

        public void setScopes(List<String> scopes) {
            this.scopes = scopes;
        }

        public Role getRole() {
            return role;
        }

        public void setRole(Role role) {
            this.role = role;
        }
    }

    public static class Idempotency {
        private long ttlHours = 24;
        private long inProgressWaitMs = 2000;
        private long inProgressPollIntervalMs = 35;
        private long staleInProgressSeconds = 300;

        public long getTtlHours() {
            return ttlHours;
        }

        public void setTtlHours(long ttlHours) {
            this.ttlHours = ttlHours;
        }

        public long getInProgressWaitMs() {
            return inProgressWaitMs;
        }

        public void setInProgressWaitMs(long inProgressWaitMs) {
            this.inProgressWaitMs = inProgressWaitMs;
        }

        public long getInProgressPollIntervalMs() {
            return inProgressPollIntervalMs;
        }

        public void setInProgressPollIntervalMs(long inProgressPollIntervalMs) {
            this.inProgressPollIntervalMs = inProgressPollIntervalMs;
        }

        public long getStaleInProgressSeconds() {
            return staleInProgressSeconds;
        }

        public void setStaleInProgressSeconds(long staleInProgressSeconds) {
            this.staleInProgressSeconds = staleInProgressSeconds;
        }
    }

    public static class Locking {
        private long pessimisticTimeoutMs = 5000;

        public long getPessimisticTimeoutMs() {
            return pessimisticTimeoutMs;
        }

        public void setPessimisticTimeoutMs(long pessimisticTimeoutMs) {
            this.pessimisticTimeoutMs = pessimisticTimeoutMs;
        }
    }

    public static class Seed {
        private boolean enabled = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}

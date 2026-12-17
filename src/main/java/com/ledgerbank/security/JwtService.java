package com.ledgerbank.security;

import com.ledgerbank.config.AppProperties;
import com.ledgerbank.domain.entity.User;
import com.ledgerbank.domain.enums.Role;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class JwtService {

    private final JwtKeyManager jwtKeyManager;
    private final AppProperties appProperties;

    public JwtService(JwtKeyManager jwtKeyManager, AppProperties appProperties) {
        this.jwtKeyManager = jwtKeyManager;
        this.appProperties = appProperties;
    }

    public Jwt issueUserAccessToken(User user) {
        return issueToken(
                user.getUsername(),
                user.getId(),
                user.getRole(),
                scopesForRole(user.getRole()),
                "user"
        );
    }

    public Jwt issueClientCredentialsToken(String clientId, UUID serviceActorId, Role role, List<String> scopes) {
        return issueToken(clientId, serviceActorId, role, scopes, "client_credentials");
    }

    private Jwt issueToken(String subject, UUID actorId, Role role, List<String> scopes, String tokenUse) {
        Instant now = Instant.now();
        long ttl = appProperties.getSecurity().getJwt().getAccessTokenTtlSeconds();
        Instant expiresAt = now.plusSeconds(ttl);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(appProperties.getSecurity().getJwt().getIssuer())
                .subject(subject)
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim("user_id", actorId.toString())
                .claim("roles", List.of(role.name()))
                .claim("scope", String.join(" ", scopes))
                .claim("token_use", tokenUse)
                .build();

        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
                .keyId(jwtKeyManager.getKeyId())
                .build();

        return jwtKeyManager.getJwtEncoder().encode(JwtEncoderParameters.from(header, claims));
    }

    public static List<String> scopesForRole(Role role) {
        return switch (role) {
            case ROLE_CUSTOMER -> List.of("accounts:read", "accounts:write", "payments:write");
            case ROLE_TELLER -> List.of("accounts:read", "accounts:write", "payments:write", "payments:deposit", "payments:reverse");
            case ROLE_AUDITOR -> List.of("accounts:read", "audit:read");
            case ROLE_ADMIN -> List.of("accounts:read", "accounts:write", "payments:write", "payments:deposit", "payments:reverse", "audit:read", "admin:write");
        };
    }
}

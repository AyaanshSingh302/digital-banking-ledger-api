package com.ledgerbank.controller;

import com.ledgerbank.config.AppProperties;
import com.ledgerbank.security.JwtKeyManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "OAuth2 Discovery", description = "JWKS public key set and OAuth2 Authorization Server metadata")
public class WellKnownController {

    private final JwtKeyManager jwtKeyManager;
    private final AppProperties appProperties;

    public WellKnownController(JwtKeyManager jwtKeyManager, AppProperties appProperties) {
        this.jwtKeyManager = jwtKeyManager;
        this.appProperties = appProperties;
    }

    @GetMapping("/.well-known/jwks.json")
    @Operation(summary = "JSON Web Key Set (public RSA keys for JWT signature verification)")
    public Map<String, Object> jwks() {
        return jwtKeyManager.getPublicJwkSet().toJSONObject();
    }

    @GetMapping("/.well-known/oauth-authorization-server")
    @Operation(summary = "RFC 8414 OAuth2 Authorization Server Metadata")
    public Map<String, Object> metadata() {
        String issuer = appProperties.getSecurity().getJwt().getIssuer();
        return Map.of(
                "issuer", issuer,
                "token_endpoint", "/api/v1/auth/token",
                "revocation_endpoint", "/api/v1/auth/revoke",
                "jwks_uri", "/.well-known/jwks.json",
                "grant_types_supported", List.of("password", "refresh_token", "client_credentials"),
                "token_endpoint_auth_methods_supported", List.of("client_secret_post"),
                "id_token_signing_alg_values_supported", List.of("RS256"),
                "scopes_supported", List.of(
                        "accounts:read",
                        "accounts:write",
                        "payments:write",
                        "payments:deposit",
                        "payments:reverse",
                        "audit:read",
                        "admin:write"
                )
        );
    }
}

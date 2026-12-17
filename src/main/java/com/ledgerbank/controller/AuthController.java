package com.ledgerbank.controller;

import com.ledgerbank.dto.auth.RegisterRequest;
import com.ledgerbank.dto.auth.RevokeTokenRequest;
import com.ledgerbank.dto.auth.TokenRequest;
import com.ledgerbank.dto.auth.TokenResponse;
import com.ledgerbank.dto.auth.UserResponse;
import com.ledgerbank.security.SecurityContextHelper;
import com.ledgerbank.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication & OAuth2", description = "Customer registration, JWT token issuance, rotation, and revocation")
public class AuthController {

    private final AuthService authService;
    private final SecurityContextHelper securityContextHelper;

    public AuthController(AuthService authService, SecurityContextHelper securityContextHelper) {
        this.authService = authService;
        this.securityContextHelper = securityContextHelper;
    }

    @PostMapping("/register")
    @Operation(summary = "Register a new customer user (always assigned ROLE_CUSTOMER)")
    public ResponseEntity<UserResponse> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        UserResponse created = authService.register(request, ClientIpResolver.resolve(httpRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/token")
    @Operation(summary = "Issue JWT access token (supports password, refresh_token, and client_credentials grants)")
    public ResponseEntity<TokenResponse> token(
            @RequestBody TokenRequest request,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(authService.issueToken(request, ClientIpResolver.resolve(httpRequest)));
    }

    @PostMapping("/revoke")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Revoke current JWT access token and optional refresh token family")
    public ResponseEntity<Void> revoke(
            @RequestBody(required = false) RevokeTokenRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        Jwt jwt = (authentication instanceof JwtAuthenticationToken jwtAuth) ? jwtAuth.getToken() : null;
        authService.revoke(jwt, request, ClientIpResolver.resolve(httpRequest));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Inspect authenticated principal profile and granted authorities")
    public ResponseEntity<Map<String, Object>> me(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwtAuth
                && "client_credentials".equals(jwtAuth.getToken().getClaimAsString("token_use"))) {
            Jwt jwt = jwtAuth.getToken();
            return ResponseEntity.ok(Map.of(
                    "actorId", jwt.getClaimAsString("user_id"),
                    "subject", jwt.getSubject(),
                    "tokenUse", "client_credentials",
                    "authorities", securityContextHelper.getAuthorities(authentication),
                    "expiresAt", jwt.getExpiresAt() != null ? jwt.getExpiresAt() : Instant.now()
            ));
        }
        UserResponse user = authService.getCurrentUser(securityContextHelper.getActorId(authentication));
        return ResponseEntity.ok(Map.of(
                "user", user,
                "authorities", securityContextHelper.getAuthorities(authentication)
        ));
    }
}

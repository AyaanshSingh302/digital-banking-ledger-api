package com.ledgerbank.service;

import com.ledgerbank.config.AppProperties;
import com.ledgerbank.domain.entity.RefreshToken;
import com.ledgerbank.domain.entity.RevokedToken;
import com.ledgerbank.domain.entity.User;
import com.ledgerbank.domain.enums.AuditOutcome;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.dto.auth.RegisterRequest;
import com.ledgerbank.dto.auth.RevokeTokenRequest;
import com.ledgerbank.dto.auth.TokenRequest;
import com.ledgerbank.dto.auth.TokenResponse;
import com.ledgerbank.dto.auth.UserResponse;
import com.ledgerbank.exception.BankingException;
import com.ledgerbank.exception.ConflictException;
import com.ledgerbank.exception.InvalidCredentialsException;
import com.ledgerbank.exception.ResourceNotFoundException;
import com.ledgerbank.repository.RefreshTokenRepository;
import com.ledgerbank.repository.RevokedTokenRepository;
import com.ledgerbank.repository.UserRepository;
import com.ledgerbank.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final RevokedTokenRepository revokedTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final AppProperties appProperties;
    private final AuditService auditService;

    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            RevokedTokenRepository revokedTokenRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            AppProperties appProperties,
            AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.revokedTokenRepository = revokedTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.appProperties = appProperties;
        this.auditService = auditService;
    }

    @Transactional
    public UserResponse register(RegisterRequest request, String clientIp) {
        String normalizedUsername = request.username().trim().toLowerCase();
        String normalizedEmail = request.email().trim().toLowerCase();

        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new ConflictException("USERNAME_TAKEN", "Username is already registered");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ConflictException("EMAIL_TAKEN", "Email is already registered");
        }

        User user = new User(
                normalizedUsername,
                normalizedEmail,
                passwordEncoder.encode(request.password()),
                request.fullName().trim(),
                Role.ROLE_CUSTOMER
        );
        User saved = userRepository.save(user);

        auditService.recordInCurrentTx(
                saved.getId(),
                saved.getUsername(),
                "USER_REGISTERED",
                "USER",
                saved.getId().toString(),
                AuditOutcome.SUCCESS,
                "Customer account registered",
                clientIp
        );

        return UserResponse.from(saved);
    }

    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public TokenResponse issueToken(TokenRequest request, String clientIp) {
        return switch (request.resolvedGrantType()) {
            case "password" -> handlePasswordGrant(request, clientIp);
            case "refresh_token" -> handleRefreshTokenGrant(request, clientIp);
            case "client_credentials" -> handleClientCredentialsGrant(request, clientIp);
            default -> throw new BankingException(
                    HttpStatus.BAD_REQUEST,
                    "UNSUPPORTED_GRANT_TYPE",
                    "Supported grant types are password, refresh_token, and client_credentials"
            );
        };
    }

    @Transactional
    public void revoke(Jwt jwt, RevokeTokenRequest request, String clientIp) {
        if (jwt != null && jwt.getId() != null && !revokedTokenRepository.existsByJti(jwt.getId())) {
            Instant expiresAt = jwt.getExpiresAt() != null ? jwt.getExpiresAt() : Instant.now().plusSeconds(3600);
            revokedTokenRepository.save(new RevokedToken(jwt.getId(), expiresAt));
        }
        if (request != null && request.refreshToken() != null && !request.refreshToken().isBlank()) {
            String hash = sha256Hex(request.refreshToken().trim());
            refreshTokenRepository.findByTokenHash(hash)
                    .ifPresent(token -> refreshTokenRepository.revokeFamily(token.getFamilyId()));
        }
        String subject = jwt != null ? jwt.getSubject() : "unknown";
        UUID actorId = jwt != null && jwt.getClaimAsString("user_id") != null
                ? UUID.fromString(jwt.getClaimAsString("user_id"))
                : null;
        auditService.recordInCurrentTx(
                actorId,
                subject,
                "TOKEN_REVOKED",
                "TOKEN",
                jwt != null ? jwt.getId() : null,
                AuditOutcome.SUCCESS,
                "Access/refresh token revoked",
                clientIp
        );
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return UserResponse.from(user);
    }

    private TokenResponse handlePasswordGrant(TokenRequest request, String clientIp) {
        if (isBlank(request.username()) || isBlank(request.password())) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "username and password are required");
        }
        String username = request.username().trim().toLowerCase();
        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(username, request.password())
            );
        } catch (AuthenticationException ex) {
            auditService.record(
                    null,
                    username,
                    "LOGIN_FAILED",
                    "AUTH",
                    username,
                    AuditOutcome.DENIED,
                    ex.getMessage(),
                    clientIp
            );
            throw new InvalidCredentialsException("Invalid username or password, or account locked");
        }

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid credentials"));

        Jwt accessToken = jwtService.issueUserAccessToken(user);
        String rawRefreshToken = createAndStoreRefreshToken(user.getId(), UUID.randomUUID());

        auditService.recordInCurrentTx(
                user.getId(),
                user.getUsername(),
                "TOKEN_ISSUED",
                "AUTH",
                user.getId().toString(),
                AuditOutcome.SUCCESS,
                "grant_type=password",
                clientIp
        );

        return toTokenResponse(accessToken, rawRefreshToken, user.getId(), user.getUsername());
    }

    private TokenResponse handleRefreshTokenGrant(TokenRequest request, String clientIp) {
        if (isBlank(request.refreshToken())) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "refreshToken is required");
        }
        String tokenHash = sha256Hex(request.refreshToken().trim());
        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid refresh token"));

        if (existing.isRevoked()) {
            refreshTokenRepository.revokeFamily(existing.getFamilyId());
            auditService.record(
                    existing.getUserId(),
                    null,
                    "REFRESH_TOKEN_REUSE_DETECTED",
                    "REFRESH_TOKEN",
                    existing.getFamilyId().toString(),
                    AuditOutcome.DENIED,
                    "Revoked refresh token reused; entire token family invalidated",
                    clientIp
            );
            throw new InvalidCredentialsException("Refresh token has already been used or revoked");
        }

        if (existing.getExpiresAt().isBefore(Instant.now())) {
            existing.setRevoked(true);
            refreshTokenRepository.save(existing);
            throw new InvalidCredentialsException("Refresh token has expired");
        }

        User user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> new InvalidCredentialsException("User no longer exists"));
        if (!user.isEnabled() || user.isLocked()) {
            refreshTokenRepository.revokeAllForUser(user.getId());
            throw new InvalidCredentialsException("User account is disabled or locked");
        }

        existing.setRevoked(true);
        refreshTokenRepository.save(existing);

        Jwt newAccessToken = jwtService.issueUserAccessToken(user);
        String newRefreshToken = createAndStoreRefreshToken(user.getId(), existing.getFamilyId());

        auditService.recordInCurrentTx(
                user.getId(),
                user.getUsername(),
                "TOKEN_REFRESHED",
                "AUTH",
                user.getId().toString(),
                AuditOutcome.SUCCESS,
                "grant_type=refresh_token",
                clientIp
        );

        return toTokenResponse(newAccessToken, newRefreshToken, user.getId(), user.getUsername());
    }

    private TokenResponse handleClientCredentialsGrant(TokenRequest request, String clientIp) {
        if (isBlank(request.clientId()) || isBlank(request.clientSecret())) {
            throw new BankingException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_REQUEST",
                    "clientId and clientSecret are required for client_credentials grant"
            );
        }
        AppProperties.ClearingService client = appProperties.getSecurity().getOauth2Clients().getClearingService();
        boolean idMatch = constantTimeEquals(request.clientId().trim(), client.getClientId());
        boolean secretMatch = constantTimeEquals(request.clientSecret(), client.getClientSecret());

        if (!idMatch || !secretMatch) {
            auditService.record(
                    null,
                    request.clientId(),
                    "CLIENT_AUTH_FAILED",
                    "OAUTH2_CLIENT",
                    request.clientId(),
                    AuditOutcome.DENIED,
                    "Invalid OAuth2 client credentials",
                    clientIp
            );
            throw new InvalidCredentialsException("Invalid OAuth2 client credentials");
        }

        List<String> grantedScopes = resolveRequestedScopes(request.scope(), client.getScopes());
        UUID serviceActorId = UUID.nameUUIDFromBytes(("oauth2-client:" + client.getClientId()).getBytes(StandardCharsets.UTF_8));
        Jwt accessToken = jwtService.issueClientCredentialsToken(
                client.getClientId(),
                serviceActorId,
                client.getRole(),
                grantedScopes
        );

        auditService.recordInCurrentTx(
                serviceActorId,
                client.getClientId(),
                "TOKEN_ISSUED",
                "OAUTH2_CLIENT",
                client.getClientId(),
                AuditOutcome.SUCCESS,
                "grant_type=client_credentials",
                clientIp
        );

        return toTokenResponse(accessToken, null, serviceActorId, client.getClientId());
    }

    private List<String> resolveRequestedScopes(List<String> requested, List<String> allowed) {
        if (requested == null || requested.isEmpty()) {
            return allowed;
        }
        List<String> filtered = requested.stream()
                .filter(allowed::contains)
                .toList();
        if (filtered.isEmpty()) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "INVALID_SCOPE", "No requested scopes are permitted");
        }
        return filtered;
    }

    private String createAndStoreRefreshToken(UUID userId, UUID familyId) {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        String tokenHash = sha256Hex(rawToken);
        Instant expiresAt = Instant.now().plusSeconds(appProperties.getSecurity().getJwt().getRefreshTokenTtlSeconds());
        refreshTokenRepository.save(new RefreshToken(tokenHash, userId, familyId, expiresAt));
        return rawToken;
    }

    private TokenResponse toTokenResponse(Jwt accessToken, String refreshToken, UUID actorId, String subject) {
        long ttl = appProperties.getSecurity().getJwt().getAccessTokenTtlSeconds();
        List<String> roles = accessToken.getClaimAsStringList("roles");
        String scope = accessToken.getClaimAsString("scope");
        return new TokenResponse(
                accessToken.getTokenValue(),
                refreshToken,
                "Bearer",
                ttl,
                scope,
                roles != null ? roles : List.of(),
                actorId,
                subject
        );
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

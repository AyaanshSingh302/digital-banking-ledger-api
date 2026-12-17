package com.ledgerbank.security;

import com.ledgerbank.repository.RevokedTokenRepository;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

public class RevokedTokenValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error REVOKED_ERROR =
            new OAuth2Error("invalid_token", "Access token has been revoked", null);
    private static final OAuth2Error MISSING_JTI_ERROR =
            new OAuth2Error("invalid_token", "Access token missing required jti claim", null);

    private final RevokedTokenRepository revokedTokenRepository;

    public RevokedTokenValidator(RevokedTokenRepository revokedTokenRepository) {
        this.revokedTokenRepository = revokedTokenRepository;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        String jti = token.getId();
        if (jti == null || jti.isBlank()) {
            return OAuth2TokenValidatorResult.failure(MISSING_JTI_ERROR);
        }
        if (revokedTokenRepository.existsByJti(jti)) {
            return OAuth2TokenValidatorResult.failure(REVOKED_ERROR);
        }
        return OAuth2TokenValidatorResult.success();
    }
}

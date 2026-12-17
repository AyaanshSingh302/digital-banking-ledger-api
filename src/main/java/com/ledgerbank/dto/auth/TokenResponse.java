package com.ledgerbank.dto.auth;

import java.util.List;
import java.util.UUID;

public record TokenResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        String scope,
        List<String> roles,
        UUID actorId,
        String subject
) {
}

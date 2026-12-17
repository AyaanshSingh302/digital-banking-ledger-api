package com.ledgerbank.dto.auth;

import java.util.List;

public record TokenRequest(
        String grantType,
        String username,
        String password,
        String refreshToken,
        String clientId,
        String clientSecret,
        List<String> scope
) {
    public String resolvedGrantType() {
        return (grantType == null || grantType.isBlank()) ? "password" : grantType.trim().toLowerCase();
    }
}

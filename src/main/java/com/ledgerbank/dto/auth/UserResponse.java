package com.ledgerbank.dto.auth;

import com.ledgerbank.domain.entity.User;
import com.ledgerbank.domain.enums.Role;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String username,
        String email,
        String fullName,
        Role role,
        boolean enabled,
        boolean locked,
        Instant createdAt
) {
    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getFullName(),
                user.getRole(),
                user.isEnabled(),
                user.isLocked(),
                user.getCreatedAt()
        );
    }
}

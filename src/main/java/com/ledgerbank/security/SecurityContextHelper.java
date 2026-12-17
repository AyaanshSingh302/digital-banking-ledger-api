package com.ledgerbank.security;

import com.ledgerbank.domain.entity.User;
import com.ledgerbank.exception.InvalidCredentialsException;
import com.ledgerbank.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class SecurityContextHelper {

    private final UserRepository userRepository;

    public SecurityContextHelper(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public UUID getActorId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new InvalidCredentialsException("Authentication required");
        }
        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
            Jwt jwt = jwtAuth.getToken();
            String userIdClaim = jwt.getClaimAsString("user_id");
            if (userIdClaim != null && !userIdClaim.isBlank()) {
                return UUID.fromString(userIdClaim);
            }
        }
        String username = authentication.getName();
        return userRepository.findByUsername(username)
                .map(User::getId)
                .orElseThrow(() -> new InvalidCredentialsException("Authenticated principal not recognized"));
    }

    public String getUsername(Authentication authentication) {
        return authentication == null ? "anonymous" : authentication.getName();
    }

    public Set<String> getAuthorities(Authentication authentication) {
        if (authentication == null) {
            return Set.of();
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }

    public boolean hasAnyRole(Authentication authentication, String... roles) {
        Set<String> authorities = getAuthorities(authentication);
        for (String role : roles) {
            String normalized = role.startsWith("ROLE_") ? role : "ROLE_" + role;
            if (authorities.contains(normalized)) {
                return true;
            }
        }
        return false;
    }
}

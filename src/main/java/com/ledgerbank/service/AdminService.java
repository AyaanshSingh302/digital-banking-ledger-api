package com.ledgerbank.service;

import com.ledgerbank.domain.entity.User;
import com.ledgerbank.domain.enums.AuditOutcome;
import com.ledgerbank.domain.enums.Role;
import com.ledgerbank.dto.auth.UserResponse;
import com.ledgerbank.exception.ResourceNotFoundException;
import com.ledgerbank.repository.RefreshTokenRepository;
import com.ledgerbank.repository.UserRepository;
import com.ledgerbank.security.SecurityContextHelper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AdminService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final SecurityContextHelper securityContextHelper;
    private final AuditService auditService;

    public AdminService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            SecurityContextHelper securityContextHelper,
            AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.securityContextHelper = securityContextHelper;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listUsers(Pageable pageable) {
        return userRepository.findAll(pageable).map(UserResponse::from);
    }

    @Transactional
    public UserResponse updateUserRole(UUID userId, Role role, Authentication authentication, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        Role previous = user.getRole();
        user.setRole(role);
        User saved = userRepository.save(user);

        auditService.recordInCurrentTx(
                securityContextHelper.getActorId(authentication),
                securityContextHelper.getUsername(authentication),
                "USER_ROLE_UPDATED",
                "USER",
                userId.toString(),
                AuditOutcome.SUCCESS,
                "Role changed from " + previous + " to " + role,
                clientIp
        );
        return UserResponse.from(saved);
    }

    @Transactional
    public UserResponse updateUserLock(UUID userId, boolean locked, Authentication authentication, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        user.setLocked(locked);
        User saved = userRepository.save(user);
        if (locked) {
            refreshTokenRepository.revokeAllForUser(userId);
        }

        auditService.recordInCurrentTx(
                securityContextHelper.getActorId(authentication),
                securityContextHelper.getUsername(authentication),
                locked ? "USER_LOCKED" : "USER_UNLOCKED",
                "USER",
                userId.toString(),
                AuditOutcome.SUCCESS,
                "User lock state set to " + locked,
                clientIp
        );
        return UserResponse.from(saved);
    }
}

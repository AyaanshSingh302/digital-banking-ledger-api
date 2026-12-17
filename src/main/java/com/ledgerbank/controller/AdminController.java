package com.ledgerbank.controller;

import com.ledgerbank.dto.audit.UpdateUserLockRequest;
import com.ledgerbank.dto.audit.UpdateUserRoleRequest;
import com.ledgerbank.dto.auth.UserResponse;
import com.ledgerbank.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Administration", description = "Role assignment and account lock management (ADMIN only)")
public class AdminController {

    private final AdminService adminService;

    public AdminController(AdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping("/users")
    @Operation(summary = "List registered users")
    public ResponseEntity<Page<UserResponse>> listUsers(@PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(adminService.listUsers(pageable));
    }

    @PatchMapping("/users/{userId}/role")
    @Operation(summary = "Assign a role to a user")
    public ResponseEntity<UserResponse> updateRole(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRoleRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(
                adminService.updateUserRole(userId, request.role(), authentication, ClientIpResolver.resolve(httpRequest))
        );
    }

    @PatchMapping("/users/{userId}/lock")
    @Operation(summary = "Lock or unlock a user account")
    public ResponseEntity<UserResponse> updateLock(
            @PathVariable UUID userId,
            @RequestBody UpdateUserLockRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest
    ) {
        return ResponseEntity.ok(
                adminService.updateUserLock(userId, request.locked(), authentication, ClientIpResolver.resolve(httpRequest))
        );
    }
}

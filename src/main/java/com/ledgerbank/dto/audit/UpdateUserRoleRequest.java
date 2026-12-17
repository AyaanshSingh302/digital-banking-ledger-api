package com.ledgerbank.dto.audit;

import com.ledgerbank.domain.enums.Role;
import jakarta.validation.constraints.NotNull;

public record UpdateUserRoleRequest(
        @NotNull(message = "role is required")
        Role role
) {
}

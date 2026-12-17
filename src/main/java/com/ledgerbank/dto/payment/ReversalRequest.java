package com.ledgerbank.dto.payment;

import jakarta.validation.constraints.Size;

public record ReversalRequest(
        @Size(max = 255, message = "reason must not exceed 255 characters")
        String reason
) {
}

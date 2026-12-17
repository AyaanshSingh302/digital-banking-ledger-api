package com.ledgerbank.dto.payment;

import com.ledgerbank.domain.enums.CurrencyCode;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record TransferRequest(
        @NotNull(message = "sourceAccountId is required")
        UUID sourceAccountId,

        @NotNull(message = "destinationAccountId is required")
        UUID destinationAccountId,

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be at least 0.01")
        @Digits(integer = 15, fraction = 4, message = "amount must have at most 15 integer digits and 4 fractional digits")
        BigDecimal amount,

        @NotNull(message = "currency is required")
        CurrencyCode currency,

        @Size(max = 255, message = "description must not exceed 255 characters")
        String description
) {
}

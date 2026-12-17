package com.ledgerbank.domain.enums;

import java.util.UUID;

public enum CurrencyCode {
    USD(UUID.fromString("00000000-0000-0000-0000-000000000001")),
    EUR(UUID.fromString("00000000-0000-0000-0000-000000000002")),
    GBP(UUID.fromString("00000000-0000-0000-0000-000000000003"));

    private final UUID systemGlAccountId;

    CurrencyCode(UUID systemGlAccountId) {
        this.systemGlAccountId = systemGlAccountId;
    }

    public UUID getSystemGlAccountId() {
        return systemGlAccountId;
    }
}

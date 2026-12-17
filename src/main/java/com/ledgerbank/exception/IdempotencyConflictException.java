package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class IdempotencyConflictException extends BankingException {

    public IdempotencyConflictException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "IDEMPOTENCY_PAYLOAD_MISMATCH", message);
    }
}

package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class MissingIdempotencyKeyException extends BankingException {

    public MissingIdempotencyKeyException(String message) {
        super(HttpStatus.BAD_REQUEST, "MISSING_IDEMPOTENCY_KEY", message);
    }
}

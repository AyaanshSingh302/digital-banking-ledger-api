package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class IdempotencyInProgressException extends BankingException {

    public IdempotencyInProgressException(String message) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS", message);
    }
}

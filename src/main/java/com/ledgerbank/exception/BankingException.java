package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class BankingException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final boolean deterministic;

    public BankingException(HttpStatus status, String errorCode, String message) {
        this(status, errorCode, message, false);
    }

    public BankingException(HttpStatus status, String errorCode, String message, boolean deterministic) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
        this.deterministic = deterministic;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public boolean isDeterministic() {
        return deterministic;
    }
}

package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class UnauthorizedOperationException extends BankingException {

    public UnauthorizedOperationException(String message) {
        super(HttpStatus.FORBIDDEN, "FORBIDDEN_OPERATION", message, true);
    }
}

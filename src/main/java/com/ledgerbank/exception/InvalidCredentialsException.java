package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class InvalidCredentialsException extends BankingException {

    public InvalidCredentialsException(String message) {
        super(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", message);
    }
}

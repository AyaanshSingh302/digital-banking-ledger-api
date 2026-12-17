package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class ConflictException extends BankingException {

    public ConflictException(String errorCode, String message) {
        super(HttpStatus.CONFLICT, errorCode, message);
    }
}

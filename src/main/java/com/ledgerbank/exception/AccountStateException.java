package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class AccountStateException extends BankingException {

    public AccountStateException(String errorCode, String message) {
        super(HttpStatus.CONFLICT, errorCode, message, true);
    }
}

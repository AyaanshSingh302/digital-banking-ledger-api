package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class InsufficientFundsException extends BankingException {

    public InsufficientFundsException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FUNDS", message, true);
    }
}

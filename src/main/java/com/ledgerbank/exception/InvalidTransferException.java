package com.ledgerbank.exception;

import org.springframework.http.HttpStatus;

public class InvalidTransferException extends BankingException {

    public InvalidTransferException(String errorCode, String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, errorCode, message, true);
    }
}

package com.logiflow.delivery.domain.exception;

public class InvalidCancellationReasonException
        extends IllegalArgumentException {

    public InvalidCancellationReasonException(String message) {
        super(message);
    }
}

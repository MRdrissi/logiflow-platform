package com.logiflow.delivery.domain.exception.validation;

public class InvalidCancellationReasonException
        extends IllegalArgumentException {

    public InvalidCancellationReasonException(String message) {
        super(message);
    }
}

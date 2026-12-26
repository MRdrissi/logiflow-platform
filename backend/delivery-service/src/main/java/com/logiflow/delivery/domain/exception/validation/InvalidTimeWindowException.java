package com.logiflow.delivery.domain.exception.validation;

public class InvalidTimeWindowException
        extends IllegalArgumentException {

    public InvalidTimeWindowException(String message) {
        super(message);
    }
}

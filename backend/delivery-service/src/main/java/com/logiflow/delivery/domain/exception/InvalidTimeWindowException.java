package com.logiflow.delivery.domain.exception;

public class InvalidTimeWindowException
        extends IllegalArgumentException {

    public InvalidTimeWindowException(String message) {
        super(message);
    }
}

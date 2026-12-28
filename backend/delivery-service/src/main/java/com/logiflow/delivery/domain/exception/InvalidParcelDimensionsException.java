package com.logiflow.delivery.domain.exception;

public class InvalidParcelDimensionsException
        extends IllegalArgumentException {

    public InvalidParcelDimensionsException(String message) {
        super(message);
    }
}

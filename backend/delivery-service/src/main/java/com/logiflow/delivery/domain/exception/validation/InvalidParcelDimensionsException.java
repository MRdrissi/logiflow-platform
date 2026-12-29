package com.logiflow.delivery.domain.exception.validation;

public class InvalidParcelDimensionsException
        extends IllegalArgumentException {

    public InvalidParcelDimensionsException(String message) {
        super(message);
    }
}

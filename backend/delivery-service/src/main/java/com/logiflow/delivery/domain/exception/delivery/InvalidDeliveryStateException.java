package com.logiflow.delivery.domain.exception.delivery;

public class InvalidDeliveryStateException
        extends RuntimeException {

    public InvalidDeliveryStateException(String message) {
        super(message);
    }
}
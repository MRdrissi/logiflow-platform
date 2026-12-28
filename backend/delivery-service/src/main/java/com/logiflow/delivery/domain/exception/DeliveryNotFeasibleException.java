package com.logiflow.delivery.domain.exception;

public class DeliveryNotFeasibleException
        extends RuntimeException {

    public DeliveryNotFeasibleException(String message) {
        super(message);
    }
}

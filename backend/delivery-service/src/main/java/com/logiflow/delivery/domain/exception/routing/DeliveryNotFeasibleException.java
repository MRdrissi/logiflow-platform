package com.logiflow.delivery.domain.exception.routing;

public class DeliveryNotFeasibleException
        extends RuntimeException {

    public DeliveryNotFeasibleException(String message) {
        super(message);
    }
}

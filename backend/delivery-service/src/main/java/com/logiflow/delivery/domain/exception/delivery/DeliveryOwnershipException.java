package com.logiflow.delivery.domain.exception.delivery;

public class DeliveryOwnershipException
        extends RuntimeException {

    public DeliveryOwnershipException() {
        super("Delivery does not belong to the actor");
    }
}
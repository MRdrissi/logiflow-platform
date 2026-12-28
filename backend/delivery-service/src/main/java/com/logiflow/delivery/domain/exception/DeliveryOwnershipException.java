package com.logiflow.delivery.domain.exception;

public class DeliveryOwnershipException
        extends RuntimeException {

    public DeliveryOwnershipException() {
        super("Delivery does not belong to the actor");
    }
}
package com.logiflow.delivery.domain.exception.delivery;

import java.util.UUID;

public class DeliveryNotFoundException
        extends RuntimeException {

    public DeliveryNotFoundException(UUID deliveryId) {

        super("Delivery not found: " + deliveryId);
    }
}
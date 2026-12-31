package com.logiflow.delivery.domain.model.enums;

// The two operations of a delivery. Each one has its own attempts.
public enum DeliveryOperation {

    PICKUP,
    DROP_OFF,
    // To the sender, after the collection.
    RETURN

}

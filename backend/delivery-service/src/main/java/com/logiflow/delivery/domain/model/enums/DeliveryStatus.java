package com.logiflow.delivery.domain.model.enums;

public enum DeliveryStatus {

    REQUESTED,
    SCHEDULED,
    PICKING_UP,
    IN_TRANSIT,
    DELIVERED,
    FAILED,
    CANCELLED;

    // Until the driver leaves for the pickup.
    public boolean isCancellable() {
        return this == REQUESTED || this == SCHEDULED;
    }
}

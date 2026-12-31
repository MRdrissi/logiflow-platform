package com.logiflow.delivery.domain.model.enums;

// Last step completed by the driver. The first two belong to PICKING_UP, the others to IN_TRANSIT.
public enum ExecutionStep {

    PICKUP_STARTED,
    PICKUP_REACHED,
    COLLECTED,
    DROP_OFF_STARTED,
    DROP_OFF_REACHED,
    RECIPIENT_VERIFIED,
    // The parcel goes back to its sender.
    RETURN_REQUIRED,
    RETURN_STARTED,
    RETURN_REACHED,
    RETURNED

}

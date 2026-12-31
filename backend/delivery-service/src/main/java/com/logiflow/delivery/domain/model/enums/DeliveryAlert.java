package com.logiflow.delivery.domain.model.enums;

// What an administrator should look at in a delivery in progress.
public enum DeliveryAlert {

    // A breakdown stopped the execution.
    INTERRUPTED,
    // The last attempt failed and the driver has not left again.
    ABSENCE,
    // Expected after the end of the agreed window.
    DELAYED,
    // The parcel goes back to its sender. No window was agreed, so it is never late.
    RETURN

}

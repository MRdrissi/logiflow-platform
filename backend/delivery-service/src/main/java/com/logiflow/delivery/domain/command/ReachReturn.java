package com.logiflow.delivery.domain.command;

import java.util.Objects;
import java.util.UUID;

// The driver is at the sender, with the parcel.
public record ReachReturn(
        UUID commandId,
        UUID deliveryId,
        int expectedVersion,
        UUID driverId
) {

    public ReachReturn {
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(driverId, "driverId");
        if (expectedVersion < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
    }
}

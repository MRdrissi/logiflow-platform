package com.logiflow.delivery.domain.command;

import java.util.Objects;
import java.util.UUID;

// The code of the sender is checked before the event is saved.
public record CollectParcel(
        UUID commandId,
        UUID deliveryId,
        int expectedVersion,
        UUID driverId
) {

    public CollectParcel {
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(driverId, "driverId");
        if (expectedVersion < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
    }
}

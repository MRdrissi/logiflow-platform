package com.logiflow.delivery.domain.command;

import java.util.Objects;
import java.util.UUID;

public record ReachPickup(
        UUID commandId,
        UUID deliveryId,
        int expectedVersion,
        UUID driverId
) {

    public ReachPickup {
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(driverId, "driverId");
        if (expectedVersion < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
    }
}

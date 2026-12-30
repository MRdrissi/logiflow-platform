package com.logiflow.delivery.domain.command;

import java.util.Objects;
import java.util.UUID;

// The handover to the recipient, whose code is already verified.
public record CompleteDelivery(
        UUID commandId,
        UUID deliveryId,
        int expectedVersion,
        UUID driverId
) {

    public CompleteDelivery {
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(driverId, "driverId");
        if (expectedVersion < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
    }
}

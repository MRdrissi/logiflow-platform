package com.logiflow.delivery.domain.command;

import java.util.Objects;
import java.util.UUID;

public record CancelDelivery(
        UUID commandId,
        UUID deliveryId,
        String actorId,
        int expectedVersion
) {

    public CancelDelivery {

        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");

        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException(
                    "Actor ID is required"
            );
        }

        if (expectedVersion < 1) {
            throw new IllegalArgumentException(
                    "Expected version must be positive"
            );
        }
    }
}
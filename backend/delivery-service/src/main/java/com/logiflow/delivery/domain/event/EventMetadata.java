package com.logiflow.delivery.domain.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record EventMetadata(
        UUID eventId,
        UUID deliveryId,
        int aggregateVersion,
        int eventSchemaVersion,
        Instant occurredAt,
        String actorId,
        UUID commandId
) {

    public EventMetadata {

        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(commandId, "commandId");

        if (aggregateVersion < 1) {
            throw new IllegalArgumentException(
                    "Aggregate version must be strictly positive"
            );
        }

        if (eventSchemaVersion < 1) {
            throw new IllegalArgumentException(
                    "Event schema version must be strictly positive"
            );
        }

        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException(
                    "Actor ID is required"
            );
        }
    }
}
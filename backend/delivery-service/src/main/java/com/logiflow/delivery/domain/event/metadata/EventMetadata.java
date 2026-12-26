package com.logiflow.delivery.domain.event.metadata;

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

    public static final int SCHEMA_VERSION = 2;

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

        if (eventSchemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported event schema version: " + eventSchemaVersion
            );
        }

        if (actorId == null || actorId.isBlank()) {
            throw new IllegalArgumentException(
                    "Actor ID is required"
            );
        }
    }
}

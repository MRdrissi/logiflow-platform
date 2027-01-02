package com.logiflow.driver.infrastructure.messaging;

import java.time.Instant;
import java.util.UUID;

// Messaging contract v1, section 2. The JSON follows the component order.
public record MessageEnvelope(
        UUID messageId,
        String type,
        int schemaVersion,
        Aggregate aggregate,
        Instant occurredAt,
        UUID correlationId,
        Object payload
) {

    public record Aggregate(String type, UUID id, int version) {
    }
}

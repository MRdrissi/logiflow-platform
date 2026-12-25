package com.logiflow.delivery.infrastructure.messaging;

import java.time.Instant;
import java.util.UUID;

// Messaging contract v1, section 2. The JSON follows the component order.
record MessageEnvelope(
        UUID messageId,
        String type,
        int schemaVersion,
        Aggregate aggregate,
        Instant occurredAt,
        UUID correlationId,
        Object payload
) {

    record Aggregate(String type, UUID id, int version) {
    }
}

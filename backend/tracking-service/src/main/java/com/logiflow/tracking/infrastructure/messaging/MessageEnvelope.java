package com.logiflow.tracking.infrastructure.messaging;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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
        JsonNode payload
) {

    // Unknown fields are ignored: optional fields may be added without a new version.
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    public MessageEnvelope {

        if (messageId == null || type == null || type.isBlank() || schemaVersion < 1
                || aggregate == null || occurredAt == null || correlationId == null
                || payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("Incomplete message envelope");
        }
    }

    public record Aggregate(String type, UUID id, int version) {

        public Aggregate {

            if (type == null || type.isBlank() || id == null || version < 1) {
                throw new IllegalArgumentException("Incomplete message aggregate");
            }
        }
    }

    public <T> T payloadAs(Class<T> type) {
        return JSON.treeToValue(payload, type);
    }

    public static MessageEnvelope parse(String content) {

        MessageEnvelope message;

        try {
            message = JSON.readValue(content, MessageEnvelope.class);
        } catch (JacksonException exception) {
            // The cause may quote personal data, and this exception is logged.
            throw new IllegalArgumentException("Invalid message envelope");
        }

        if (message == null) {
            throw new IllegalArgumentException("Invalid message envelope");
        }

        return message;
    }
}

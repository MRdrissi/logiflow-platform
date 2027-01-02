package com.logiflow.tracking.infrastructure.messaging.handler;

import com.logiflow.tracking.infrastructure.messaging.MessageEnvelope;

import tools.jackson.core.JacksonException;

import java.util.UUID;

// Never quote a payload in an exception: it is logged.
final class EventFields {

    private EventFields() {
    }

    static void require(MessageEnvelope event, String aggregateType) {
        if (event.schemaVersion() != 1 || !aggregateType.equals(event.aggregate().type())) {
            throw invalid();
        }
    }

    static <T> T body(MessageEnvelope event, Class<T> type) {
        try {
            return event.payloadAs(type);
        } catch (JacksonException malformed) {
            throw invalid();
        }
    }

    static UUID id(MessageEnvelope event, String name) {
        try {
            return UUID.fromString(text(event, name));
        } catch (IllegalArgumentException malformed) {
            throw invalid();
        }
    }

    static String text(MessageEnvelope event, String name) {
        String value = optional(event, name);
        if (value == null) {
            throw invalid();
        }
        return value;
    }

    static String optional(MessageEnvelope event, String name) {
        var value = event.payload().path(name);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isString() || value.stringValue().isBlank()) {
            throw invalid();
        }
        return value.stringValue();
    }

    static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid event");
    }
}

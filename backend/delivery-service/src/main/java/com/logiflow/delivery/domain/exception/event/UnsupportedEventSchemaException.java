package com.logiflow.delivery.domain.exception.event;

import java.util.UUID;

// A stored event uses a schema this service cannot interpret. It is never rewritten.
public class UnsupportedEventSchemaException
        extends IllegalStateException {

    private final UUID eventId;
    private final int schemaVersion;

    public UnsupportedEventSchemaException(UUID eventId, int schemaVersion) {

        super("Unsupported event schema version " + schemaVersion
                + " for event " + eventId);

        this.eventId = eventId;
        this.schemaVersion = schemaVersion;
    }

    public UUID eventId() {
        return eventId;
    }

    public int schemaVersion() {
        return schemaVersion;
    }
}

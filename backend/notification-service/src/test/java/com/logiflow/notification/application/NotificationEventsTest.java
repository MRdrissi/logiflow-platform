package com.logiflow.notification.application;

import com.logiflow.notification.infrastructure.messaging.MessageEnvelope;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NotificationEventsTest {

    // Without stores: saving a notification would fail.
    private final NotificationEvents events = new NotificationEvents(null, null, null, null);

    private static MessageEnvelope message(String type, String aggregate) {
        return new MessageEnvelope(UUID.randomUUID(), type, 1,
                new MessageEnvelope.Aggregate(aggregate, UUID.randomUUID(), 1), Instant.now(),
                UUID.randomUUID(), JsonMapper.builder().build().createObjectNode());
    }

    @Test
    void theStopsOfARouteNotifyNobody() {
        assertDoesNotThrow(() -> events.driverEvent(message("RouteUpdated", "Route")));
    }

    @Test
    void anUnknownMessageIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> events.driverEvent(message("Unknown", "Route")));
    }
}

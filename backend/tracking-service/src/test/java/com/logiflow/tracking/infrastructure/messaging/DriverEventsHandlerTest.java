package com.logiflow.tracking.infrastructure.messaging;

import com.logiflow.tracking.infrastructure.messaging.handler.DriverEventsHandler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DriverEventsHandlerTest {

    // Without stores: a change of the tracking would fail.
    private final DriverEventsHandler handler = new DriverEventsHandler(null, null);

    private static MessageEnvelope message(String type) {
        return new MessageEnvelope(UUID.randomUUID(), type, 1,
                new MessageEnvelope.Aggregate("Delivery", UUID.randomUUID(), 6), Instant.now(),
                UUID.randomUUID(), JsonMapper.builder().build().createObjectNode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DeliveryTransferPlanned", "DeliveryReplacementNotFound"})
    void acceptsTheMessagesOfTheNotifications(String type) {
        assertDoesNotThrow(() -> handler.handle(message(type)));
    }

    @Test
    void rejectsAnUnknownMessage() {
        assertThrows(IllegalArgumentException.class, () -> handler.handle(message("Unknown")));
    }
}

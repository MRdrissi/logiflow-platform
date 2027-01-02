package com.logiflow.notification.infrastructure;

import com.logiflow.notification.infrastructure.messaging.EventMessages;
import com.logiflow.notification.infrastructure.messaging.MessageEnvelope;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EventMessagesTest {

    private static final String DRIVER = "5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21";

    private static MessageEnvelope message(String type, int version, String payload) {
        return MessageEnvelope.parse("""
                {"messageId": "%s", "type": "%s", "schemaVersion": 1,
                 "aggregate": {"type": "Delivery", "id": "%s", "version": %d},
                 "occurredAt": "2027-01-10T12:00:00Z", "correlationId": "%s", "payload": %s}
                """.formatted(UUID.randomUUID(), type, UUID.randomUUID(), version, UUID.randomUUID(), payload));
    }

    @Test
    void theCreationGivesTheReferenceTheClientAndThePromisedTime() {
        String payload = """
                {"reference": "LF-1", %s "destination": {"address": {"street": "Avenue Hassan II"},
                 "timeWindow": {"startAt": "2027-01-11T10:45:00Z", "endAt": "2027-01-11T11:15:00Z"}}}
                """;
        var event = EventMessages.delivery(message("DeliveryCreated", 1,
                payload.formatted("\"clientId\": \"client\",")));
        assertEquals("LF-1", event.reference());
        assertEquals("client", event.clientId());
        assertEquals(Instant.parse("2027-01-11T11:15:00Z"), event.dropOffEndAt());

        // Published by an older Delivery Service.
        assertNull(EventMessages.delivery(message("DeliveryCreated", 1, payload.formatted(""))).clientId());
    }

    @Test
    void theOtherEventsGiveTheirDriver() {
        var event = EventMessages.delivery(message("DeliveryCollected", 5,
                "{\"driverId\": \"%s\"}".formatted(DRIVER)));
        assertEquals(UUID.fromString(DRIVER), event.driverId());
        assertEquals(5, event.version());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "DeliveryTeleported | {}",
            "DeliveryAssigned | {}",
            "DeliveryAssigned | {\"driverId\": \"Avenue Hassan II\"}",
            "DeliveryCreated | {\"reference\": \"LF-1\"}",
            "DeliveryReassigned | {\"driverId\": \"5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21\"}"
    })
    void anInvalidMessageIsRejectedWithoutQuotingIt(String type, String payload) {
        var exception = assertThrows(IllegalArgumentException.class,
                () -> EventMessages.delivery(message(type, 1, payload)));
        assertEquals("Invalid event message", exception.getMessage());
    }
}

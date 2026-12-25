package com.logiflow.delivery.infrastructure.messaging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MessageEnvelopeTest {

    private static final String MESSAGE = """
            {
              "messageId": "5f0c7f0e-3b52-4c1e-9a55-0d2f6a1c7b10",
              "type": "DeliveryCancelled",
              "schemaVersion": 1,
              "aggregate": {
                "type": "Delivery",
                "id": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                "version": 2
              },
              "occurredAt": "2027-01-10T12:15:00Z",
              "correlationId": "7e4d0b52-90c1-4b1f-a0c6-3f1f0a7f9d22",
              "payload": {"reason": "OTHER"}
            }
            """;

    @Test
    void shouldReadContractMessage() {

        MessageEnvelope message = MessageEnvelope.parse(MESSAGE);

        assertEquals(UUID.fromString("5f0c7f0e-3b52-4c1e-9a55-0d2f6a1c7b10"), message.messageId());
        assertEquals("DeliveryCancelled", message.type());
        assertEquals(1, message.schemaVersion());
        assertEquals(2, message.aggregate().version());
        assertEquals(Instant.parse("2027-01-10T12:15:00Z"), message.occurredAt());
        assertEquals("OTHER", message.payload().get("reason").asString());
    }

    @Test
    void shouldIgnoreUnknownFields() {

        String extended = MESSAGE.replaceFirst("\\{", "{\"traceId\": \"new-field\",");

        assertEquals(MessageEnvelope.parse(MESSAGE), MessageEnvelope.parse(extended));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "messageId", "type", "schemaVersion", "aggregate",
            "occurredAt", "correlationId", "payload"
    })
    void shouldRejectMissingField(String field) {

        String incomplete = MESSAGE.replaceFirst("\"" + field + "\"", "\"unknown\"");

        assertThrows(IllegalArgumentException.class, () -> MessageEnvelope.parse(incomplete));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "{}", "not json"})
    void shouldRejectInvalidContent(String content) {

        assertThrows(IllegalArgumentException.class, () -> MessageEnvelope.parse(content));
    }

    @Test
    void shouldNotQuoteContentInError() {

        String invalid = MESSAGE.replace("2027-01-10T12:15:00Z", "Avenue Mohammed V");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class, () -> MessageEnvelope.parse(invalid));

        assertEquals("Invalid message envelope", exception.getMessage());
        assertNull(exception.getCause());
    }
}

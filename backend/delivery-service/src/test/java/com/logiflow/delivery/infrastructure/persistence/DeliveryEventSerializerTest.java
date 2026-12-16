package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.EventMetadata;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryEventSerializerTest {

    private final DeliveryEventSerializer serializer =
            new DeliveryEventSerializer();

    private EventMetadata metadata(
            int aggregateVersion,
            int schemaVersion
    ) {

        return new EventMetadata(
                UUID.randomUUID(),
                UUID.randomUUID(),
                aggregateVersion,
                schemaVersion,
                Instant.parse("2026-12-09T10:00:00Z"),
                "client-001",
                UUID.randomUUID()
        );
    }

    @Test
    void shouldSerializeAndDeserializeCreatedEvent() {

        DeliveryCreated original = new DeliveryCreated(
                metadata(1, 2),
                "client-001",
                PICKUP,
                DESTINATION,
                PARCEL
        );

        String payload = serializer.serialize(original);

        assertTrue(payload.contains("\"clientId\""));
        assertTrue(payload.contains("\"pickup\""));
        assertTrue(payload.contains("\"parcel\""));

        assertFalse(payload.contains("\"metadata\""));
        assertFalse(payload.contains("\"eventId\""));
        assertFalse(payload.contains("\"aggregateVersion\""));

        DeliveryCreated reconstructed = assertInstanceOf(
                DeliveryCreated.class,
                serializer.deserialize(
                        original.eventType(),
                        original.metadata(),
                        payload
                )
        );

        assertEquals(original, reconstructed);
    }

    @Test
    void shouldSerializeAndDeserializeCancelledEvent() {

        DeliveryCancelled original =
                new DeliveryCancelled(metadata(2, 2));

        String payload = serializer.serialize(original);

        assertEquals("{}", payload);

        assertEquals(
                original,
                serializer.deserialize(
                        original.eventType(),
                        original.metadata(),
                        payload
                )
        );
    }

    @Test
    void shouldRejectUnsupportedEventType() {

        assertThrows(
                IllegalArgumentException.class,
                () -> serializer.deserialize(
                        "UnknownEvent",
                        metadata(1, 2),
                        "{}"
                )
        );
    }

    @Test
    void shouldRejectUnsupportedSchemaVersion() {

        assertThrows(IllegalArgumentException.class, () -> metadata(2, 3));
        assertThrows(IllegalArgumentException.class, () -> metadata(1, 0));
    }

    @Test
    void shouldRejectInvalidCancellationPayload() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> serializer.deserialize(
                                DeliveryCancelled.TYPE,
                                metadata(2, 2),
                                "{\"reason\":\"invalid\"}"
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> serializer.deserialize(
                                DeliveryCancelled.TYPE,
                                metadata(2, 2),
                                "[]"
                        )
                )
        );
    }
}

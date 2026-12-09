package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.EventMetadata;
import com.logiflow.delivery.domain.model.Address;
import com.logiflow.delivery.domain.model.Parcel;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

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
                metadata(1, 1),
                "client-001",
                new Address(
                        "Avenue Mohammed V",
                        "Rabat",
                        null,
                        "MA"
                ),
                new Address(
                        "Avenue Hassan II",
                        "Sale",
                        "11000",
                        "MA"
                ),
                new Parcel(
                        "Documents",
                        new BigDecimal("0.500")
                ),
                null
        );

        String payload = serializer.serialize(original);

        assertTrue(payload.contains("\"clientId\""));
        assertTrue(payload.contains("\"pickupAddress\""));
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
                new DeliveryCancelled(metadata(2, 1));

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
                        metadata(1, 1),
                        "{}"
                )
        );
    }

    @Test
    void shouldRejectUnsupportedSchemaVersion() {

        EventMetadata unsupported = metadata(2, 2);

        assertThrows(
                IllegalArgumentException.class,
                () -> serializer.deserialize(
                        DeliveryCancelled.TYPE,
                        unsupported,
                        "{}"
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> serializer.serialize(
                        new DeliveryCancelled(unsupported)
                )
        );
    }

    @Test
    void shouldRejectInvalidCancellationPayload() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> serializer.deserialize(
                                DeliveryCancelled.TYPE,
                                metadata(2, 1),
                                "{\"reason\":\"invalid\"}"
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> serializer.deserialize(
                                DeliveryCancelled.TYPE,
                                metadata(2, 1),
                                "[]"
                        )
                )
        );
    }
}
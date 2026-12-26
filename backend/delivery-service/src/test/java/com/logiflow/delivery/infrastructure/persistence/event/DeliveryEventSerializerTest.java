package com.logiflow.delivery.infrastructure.persistence.event;

import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;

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
                REFERENCE,
                PICKUP,
                DESTINATION,
                PARCEL,
                QUOTE_ID,
                PRICE
        );

        String payload = serializer.serialize(original);

        assertTrue(payload.contains("\"clientId\""));
        assertTrue(payload.contains("\"reference\":\"LF-20270110-0042\""));
        assertTrue(payload.contains("\"pickup\""));
        assertTrue(payload.contains("\"parcel\""));
        assertTrue(payload.contains("\"quoteId\":\"" + QUOTE_ID + "\""));
        assertTrue(payload.contains("\"price\":{\"amount\":35.00,\"currency\":\"MAD\"}"));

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
    void shouldRestorePriceWithoutRecalculation() {

        DeliveryCreated original = new DeliveryCreated(metadata(1, 2), "client-001",
                REFERENCE, PICKUP, DESTINATION, PARCEL, QUOTE_ID, PRICE);
        String stored = serializer.serialize(original);

        DeliveryCreated replayed = assertInstanceOf(DeliveryCreated.class,
                serializer.deserialize(DeliveryCreated.TYPE, original.metadata(), stored));

        assertEquals(PRICE, replayed.price());
        assertEquals(stored, serializer.serialize(replayed));
    }

    @Test
    void shouldRejectCreationPayloadWithoutConfirmedData() {

        DeliveryCreated original = new DeliveryCreated(metadata(1, 2), "client-001",
                REFERENCE, PICKUP, DESTINATION, PARCEL, QUOTE_ID, PRICE);
        String payload = serializer.serialize(original);

        for (String field : new String[] {
                ",\"quoteId\":\"" + QUOTE_ID + "\"",
                ",\"price\":{\"amount\":35.00,\"currency\":\"MAD\"}",
                "\"reference\":\"" + REFERENCE + "\","}) {
            assertTrue(payload.contains(field), field);
            String incomplete = payload.replace(field, "");
            assertThrows(RuntimeException.class, () -> serializer.deserialize(
                    DeliveryCreated.TYPE, original.metadata(), incomplete), field);
        }

        String otherCurrency = payload.replace("\"MAD\"", "\"EUR\"");
        assertThrows(RuntimeException.class, () -> serializer.deserialize(
                DeliveryCreated.TYPE, original.metadata(), otherCurrency));
    }

    @Test
    void shouldSerializeAndDeserializeCancelledEvent() {

        DeliveryCancelled original =
                new DeliveryCancelled(metadata(2, 2), CANCELLATION);

        String payload = serializer.serialize(original);

        assertEquals(
                "{\"reason\":\"OTHER\",\"comment\":\"The recipient is unavailable.\"}",
                payload
        );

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
                                "{}"
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> serializer.deserialize(
                                DeliveryCancelled.TYPE,
                                metadata(2, 2),
                                "{\"reason\":\"OTHER\",\"comment\":null}"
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

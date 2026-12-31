package com.logiflow.delivery.infrastructure.persistence.event;

import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryDropOffReached;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryInterrupted;
import com.logiflow.delivery.domain.event.DeliveryPickupReached;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryRecipientVerified;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.event.DeliveryReturnReached;
import com.logiflow.delivery.domain.event.DeliveryReturnRequired;
import com.logiflow.delivery.domain.event.DeliveryReturnStarted;
import com.logiflow.delivery.domain.event.DeliveryReturned;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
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

    @Test
    void assignmentRoundTripsUsingOnlyItsTwoIds() {
        var pair = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var assigned = new DeliveryAssigned(metadata(2, 2), pair);
        String payload = serializer.serialize(assigned);
        assertEquals("""
                {"driverId":"%s","routeId":"%s"}""".formatted(pair.driverId(), pair.routeId()), payload);
        assertEquals(assigned, serializer.deserialize(assigned.eventType(), assigned.metadata(), payload));
    }

    @Test
    void reassignmentRoundTripsBothRoutesWithSchemaTwo() {
        var first = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var next = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var event = new DeliveryReassigned(metadata(3, 2), first, next);
        String payload = serializer.serialize(event);
        assertEquals(event, serializer.deserialize(event.eventType(), event.metadata(), payload));
        assertFalse(payload.contains("metadata"));
    }

    @Test
    void aResumptionKeepsBothDriversAndTheExpectedArrival() {
        var event = new DeliveryResumed(metadata(7, 2), new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID()),
                new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID()), Instant.parse("2027-01-11T10:38:00Z"));
        String payload = serializer.serialize(event);
        assertTrue(payload.endsWith("\"estimatedArrivalAt\":\"2027-01-11T10:38:00Z\"}"), payload);
        assertEquals(event, serializer.deserialize(event.eventType(), event.metadata(), payload));
        assertThrows(IllegalArgumentException.class, () -> serializer.deserialize(
                event.eventType(), event.metadata(), payload.replace("estimatedArrivalAt", "other")));
    }

    @Test
    void incompleteOrMalformedAssignmentsCannotBeReplayed() {
        String pair = """
                {"driverId":"%s","routeId":"%s"}""".formatted(UUID.randomUUID(), UUID.randomUUID());
        for (String invalid : new String[]{"null", "{}", "[]", "{", pair.replace("driverId", "other"),
                pair.replace("routeId", "other"), pair.replaceFirst("[0-9a-f]{8}-", "bad-")}) {
            assertThrows(IllegalArgumentException.class, () ->
                    serializer.deserialize(DeliveryAssigned.TYPE, metadata(2, 2), invalid));
        }
        assertThrows(IllegalArgumentException.class, () ->
                serializer.deserialize(DeliveryReassigned.TYPE, metadata(3, 2), pair));
    }

    @Test
    void pickupStartRoundTripsAndRequiresItsAssignment() {
        var event = new DeliveryPickupStarted(metadata(3, 2),
                new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID()));
        assertEquals(event, serializer.deserialize(event.eventType(), event.metadata(), serializer.serialize(event)));
        assertThrows(IllegalArgumentException.class, () ->
                serializer.deserialize(DeliveryPickupStarted.TYPE, metadata(3, 2), "{}"));
    }

    // Stored before EPIC-04. The new events must not change how these payloads are read.
    @Test
    void historyStoredBeforeTheExecutionStillReplays() {
        String driver = "5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21";
        String route = "e3c9a7d4-51b8-4f06-9c2a-8d7b1f4e6a20";
        String pair = "{\"driverId\":\"" + driver + "\",\"routeId\":\"" + route + "\"}";
        UUID id = UUID.randomUUID();
        var created = new DeliveryCreated(stored(id, 1, "client-001"), "client-001",
                REFERENCE, PICKUP, DESTINATION, PARCEL, QUOTE_ID, PRICE);
        var delivery = Delivery.rehydrate(List.of(
                serializer.deserialize("DeliveryCreated", created.metadata(), serializer.serialize(created)),
                serializer.deserialize("DeliveryAssigned", stored(id, 2, "assignment-service"), pair),
                serializer.deserialize("DeliveryPickupStarted", stored(id, 3, driver), pair)));
        assertEquals(DeliveryStatus.PICKING_UP, delivery.status());
        assertEquals(UUID.fromString(driver), delivery.assignment().driverId());
        assertEquals(3, delivery.version());
    }

    private static EventMetadata stored(UUID deliveryId, int version, String actor) {
        return new EventMetadata(UUID.randomUUID(), deliveryId, version, 2,
                Instant.parse("2026-12-09T10:00:00Z"), actor, UUID.randomUUID());
    }

    @Test
    void aFailedAttemptKeepsItsOperationAndItsNumber() {
        var event = new DeliveryAttemptFailed(metadata(8, 2),
                new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID()), DeliveryOperation.DROP_OFF, 2);
        String payload = serializer.serialize(event);
        assertTrue(payload.endsWith("\"operation\":\"DROP_OFF\",\"attempt\":2}"), payload);
        assertEquals(event, serializer.deserialize(event.eventType(), event.metadata(), payload));
        assertThrows(IllegalArgumentException.class, () -> serializer.deserialize(
                event.eventType(), event.metadata(), payload.replace("\"attempt\":2", "\"other\":2")));
    }

    @Test
    void executionStepsRoundTripUsingOnlyTheDriverAndRoute() {
        var pair = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var last = metadata(12, 2);
        for (DeliveryEvent event : List.of(new DeliveryPickupReached(last, pair), new DeliveryCollected(last, pair),
                new DeliveryDropOffStarted(last, pair), new DeliveryDropOffReached(last, pair),
                new DeliveryRecipientVerified(last, pair), new DeliveryCompleted(last, pair), new DeliveryInterrupted(last, pair),
                new DeliveryReturnRequired(last, pair), new DeliveryReturnStarted(last, pair),
                new DeliveryReturnReached(last, pair), new DeliveryReturned(last, pair),
                new DeliveryFailed(last, pair))) {
            String payload = serializer.serialize(event);
            assertEquals("""
                    {"driverId":"%s","routeId":"%s"}""".formatted(pair.driverId(), pair.routeId()), payload);
            assertEquals(event, serializer.deserialize(event.eventType(), last, payload));
            assertThrows(IllegalArgumentException.class,
                    () -> serializer.deserialize(event.eventType(), last, "{}"));
        }
    }
}

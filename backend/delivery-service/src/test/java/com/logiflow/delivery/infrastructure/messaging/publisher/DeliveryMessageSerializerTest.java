package com.logiflow.delivery.infrastructure.messaging.publisher;

import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryRecipientVerified;
import com.logiflow.delivery.domain.event.DeliveryReturnRequired;
import com.logiflow.delivery.domain.event.DeliveryReturned;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryMessageSerializerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final DeliveryMessageSerializer serializer =
            new DeliveryMessageSerializer();

    private static EventMetadata metadata(int version) {

        return new EventMetadata(
                UUID.fromString("c2a7a3de-6a0e-4a53-8f0b-7d3f5f1f2a01"),
                UUID.fromString("a18a512b-7f91-44ac-8f07-c5e29e2db311"),
                version,
                EventMetadata.SCHEMA_VERSION,
                Instant.parse("2027-01-10T12:00:00Z"),
                "client-001",
                UUID.fromString("1b9317ad-617d-4da9-b538-d3fd2c20c786")
        );
    }

    // Exact comparison: an additional field would publish data outside the contract.
    private static void assertMessage(String expected, String actual) {

        assertEquals(JSON.readTree(expected), JSON.readTree(actual));
    }

    @Test
    void shouldFollowCreatedMessageContract() {

        DeliveryCreated event = new DeliveryCreated(
                metadata(1), "client-001", REFERENCE,
                PICKUP, DESTINATION, PARCEL, QUOTE_ID, PRICE
        );

        assertMessage("""
                {
                  "messageId": "c2a7a3de-6a0e-4a53-8f0b-7d3f5f1f2a01",
                  "type": "DeliveryCreated",
                  "schemaVersion": 1,
                  "aggregate": {
                    "type": "Delivery",
                    "id": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                    "version": 1
                  },
                  "occurredAt": "2027-01-10T12:00:00Z",
                  "correlationId": "1b9317ad-617d-4da9-b538-d3fd2c20c786",
                  "payload": {
                    "reference": "LF-20270110-0042",
                    "clientId": "client-001",
                    "pickup": {
                      "address": {"street": "Avenue Mohammed V", "city": "Rabat",
                                  "postalCode": "10000", "countryCode": "MA",
                                  "latitude": 34.016, "longitude": -6.835},
                      "timeWindow": {"startAt": "2099-01-11T09:45:00Z",
                                     "endAt": "2099-01-11T10:15:00Z"}
                    },
                    "destination": {
                      "address": {"street": "Avenue Hassan II", "city": "Sale",
                                  "postalCode": null, "countryCode": "MA",
                                  "latitude": 34.038, "longitude": -6.807},
                      "timeWindow": {"startAt": "2099-01-11T10:45:00Z",
                                     "endAt": "2099-01-11T11:15:00Z"}
                    },
                    "parcel": {"category": "DOCUMENTS", "description": "Documents",
                               "fragile": false, "weightKg": 0.5,
                               "lengthCm": 32, "widthCm": 24, "heightCm": 2}
                  }
                }
                """, serializer.serialize(event));
    }

    @Test
    void shouldFollowCancelledMessageContract() {

        DeliveryCancelled event =
                new DeliveryCancelled(metadata(2), CANCELLATION);

        assertMessage("""
                {
                  "messageId": "c2a7a3de-6a0e-4a53-8f0b-7d3f5f1f2a01",
                  "type": "DeliveryCancelled",
                  "schemaVersion": 1,
                  "aggregate": {
                    "type": "Delivery",
                    "id": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
                    "version": 2
                  },
                  "occurredAt": "2027-01-10T12:00:00Z",
                  "correlationId": "1b9317ad-617d-4da9-b538-d3fd2c20c786",
                  "payload": {"reason": "OTHER"}
                }
                """, serializer.serialize(event));
    }

    @Test
    void assignmentPublishesOnlyTheCurrentDriverAndRoute() {
        var pair = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var event = new DeliveryAssigned(metadata(2), pair);
        var envelope = MessageEnvelope.parse(serializer.serialize(event));
        assertEquals("DeliveryAssigned", envelope.type());
        assertEquals(1, envelope.schemaVersion());
        assertEquals(2, envelope.aggregate().version());
        assertEquals(event.metadata().eventId(), envelope.messageId());
        assertEquals(event.metadata().commandId(), envelope.correlationId());
        assertEquals(JSON.readTree("""
                {"driverId":"%s","routeId":"%s"}""".formatted(pair.driverId(), pair.routeId())),
                envelope.payload());
    }

    @Test
    void reassignmentPublishesOnlyOldAndNewIdentifiers() {
        var previous = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var current = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var event = new DeliveryReassigned(metadata(3), previous, current);
        var envelope = MessageEnvelope.parse(serializer.serialize(event));
        assertEquals("DeliveryReassigned", envelope.type());
        assertEquals(1, envelope.schemaVersion());
        assertEquals(3, envelope.aggregate().version());
        assertEquals(event.metadata().deliveryId(), envelope.aggregate().id());
        assertEquals(JSON.readTree("""
                {"previousDriverId":"%s","previousRouteId":"%s","driverId":"%s","routeId":"%s"}
                """.formatted(previous.driverId(), previous.routeId(), current.driverId(), current.routeId())),
                envelope.payload());
    }

    @Test
    void pickupStartPublishesOnlyTheDriverAndRoute() {
        var pair = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        var envelope = MessageEnvelope.parse(serializer.serialize(new DeliveryPickupStarted(metadata(3), pair)));
        assertEquals("DeliveryPickupStarted", envelope.type());
        assertEquals(3, envelope.aggregate().version());
        assertEquals(JSON.readTree("""
                {"driverId":"%s","routeId":"%s"}""".formatted(pair.driverId(), pair.routeId())),
                envelope.payload());
    }

    @Test
    void executionStepsPublishOnlyTheDriverAndRoute() {
        var pair = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
        for (var event : List.of(new DeliveryCollected(metadata(8), pair), new DeliveryCompleted(metadata(9), pair),
                new DeliveryRecipientVerified(metadata(8), pair),
                new DeliveryReturnRequired(metadata(8), pair), new DeliveryReturned(metadata(11), pair),
                new DeliveryFailed(metadata(8), pair))) {
            var envelope = MessageEnvelope.parse(serializer.serialize(event));
            assertEquals(event.eventType(), envelope.type());
            assertEquals(JSON.readTree("""
                    {"driverId":"%s","routeId":"%s"}""".formatted(pair.driverId(), pair.routeId())),
                    envelope.payload());
        }
    }
}

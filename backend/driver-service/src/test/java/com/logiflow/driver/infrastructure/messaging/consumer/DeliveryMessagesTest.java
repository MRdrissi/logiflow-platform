package com.logiflow.driver.infrastructure.messaging.consumer;

import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Map;

import static com.logiflow.driver.DriverFixtures.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryMessagesTest {
    private final JsonMapper json = JsonMapper.builder().build();

    private DeliveryEnvelope created(Map<String, Object> parcel) {
        var object = new DeliveryEnvelope(randomUUID(), "DeliveryCreated", 1,
                new DeliveryEnvelope.Aggregate("Delivery", randomUUID(), 1), NOW, randomUUID(),
                json.valueToTree(Map.of("reference", MISSION.reference(), "pickup", MISSION.pickup(),
                        "destination", MISSION.destination(), "parcel", parcel, "extra", "ignored")));
        return DeliveryEnvelope.parse(json.writeValueAsString(object));
    }

    @Test
    void decimalSidesAreMultipliedInCentimetresBeforeConversion() {
        var envelope = created(Map.of("lengthCm", 12.5, "widthCm", 2.5, "heightCm", 4,
                "category", "BOOKS", "fragile", true, "weightKg", 0.375));
        var job = DeliveryMessages.job(envelope);
        assertEquals(0, new BigDecimal("0.000125").compareTo(job.parcel().volumeM3()));
        assertTrue(job.parcel().fragile());
        assertEquals(MISSION.route().date(), job.routeDate());
    }

    @Test
    void missingFragilityAndNonPositiveDimensionsAreRejected() {
        var missing = created(Map.of("lengthCm", 1, "widthCm", 1, "heightCm", 1,
                "category", "BOOKS", "weightKg", 1));
        var negative = created(Map.of("lengthCm", -1, "widthCm", -2, "heightCm", 1,
                "category", "BOOKS", "weightKg", 1, "fragile", false));
        assertThrows(IllegalArgumentException.class, () -> DeliveryMessages.validate(missing));
        assertThrows(IllegalArgumentException.class, () -> DeliveryMessages.validate(negative));
    }

    @Test
    void unknownTypesAndOutOfContractVersionsAreRejected() {
        var aggregate = new DeliveryEnvelope.Aggregate("Delivery", randomUUID(), 1);
        var payload = json.createObjectNode().put("reason", "OTHER");
        for (String type : new String[]{"DeliveryCancelled", "DeliveryAssigned", "Unrecognized"}) {
            var envelope = new DeliveryEnvelope(randomUUID(), type, 1, aggregate, NOW, randomUUID(), payload);
            assertThrows(IllegalArgumentException.class, () -> DeliveryMessages.validate(envelope));
        }
    }

    @Test
    void aPickupStartNeedsTheDriverTheRouteAndAnAssignedVersion() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString());
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickupStart(3, payload)));
        assertThrows(IllegalArgumentException.class, () -> DeliveryMessages.validate(pickupStart(2, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickupStart(3, json.createObjectNode())));
    }

    @Test
    void aCollectionFollowsAnArrival() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString());
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryCollected", 5, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryCollected", 4, payload)));
    }

    @Test
    void anInterruptionFollowsAPickupStart() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString());
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryInterrupted", 4, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryInterrupted", 3, payload)));
    }

    @Test
    void aFailedAttemptNeedsItsOperationAndItsNumber() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString()).put("operation", "PICKUP").put("attempt", 2);
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryAttemptFailed", 5, payload)));
        for (var invalid : java.util.List.of(payload.deepCopy().put("attempt", 3),
                payload.deepCopy().put("operation", "RETURN"),
                payload.deepCopy().put("operation", "TRANSFER"),
                payload.deepCopy().put("operation", "DROP_OFF"))) {
            assertThrows(IllegalArgumentException.class, () ->
                    DeliveryMessages.validate(pickup("DeliveryAttemptFailed", 5, invalid)));
        }
    }

    @Test
    void theReturnFollowsTheDropOff() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString());
        var first = java.util.Map.of("DeliveryFailed", 6, "DeliveryReturnRequired", 8,
                "DeliveryReturnStarted", 9, "DeliveryReturnReached", 10, "DeliveryReturned", 11);
        first.forEach((type, version) -> {
            assertDoesNotThrow(() -> DeliveryMessages.validate(pickup(type, version, payload)));
            assertThrows(IllegalArgumentException.class,
                    () -> DeliveryMessages.validate(pickup(type, version - 1, payload)));
        });
        payload.put("operation", "RETURN").put("attempt", 3);
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryAttemptFailed", 11, payload)));
    }

    @Test
    void theDropOffFollowsTheCollection() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString());
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryDropOffStarted", 6, payload)));
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryDropOffReached", 7, payload)));
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryRecipientVerified", 8, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryRecipientVerified", 7, payload)));
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryCompleted", 9, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryCompleted", 8, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryDropOffStarted", 5, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryDropOffReached", 6, payload)));
    }

    @Test
    void aResumptionFollowsAnInterruptedTransportAndNamesBothDrivers() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString());
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryResumed", 7, payload)));
        payload.put("previousDriverId", randomUUID().toString()).put("previousRouteId", randomUUID().toString())
                .put("estimatedArrivalAt", "2027-01-11T10:38:00Z");
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryResumed", 7, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryResumed", 6, payload)));
    }

    @Test
    void anArrivalFollowsAPickupStart() {
        var payload = json.createObjectNode().put("driverId", randomUUID().toString())
                .put("routeId", randomUUID().toString());
        assertDoesNotThrow(() -> DeliveryMessages.validate(pickup("DeliveryPickupReached", 4, payload)));
        assertThrows(IllegalArgumentException.class, () ->
                DeliveryMessages.validate(pickup("DeliveryPickupReached", 3, payload)));
        assertThrows(IllegalArgumentException.class, () -> DeliveryMessages.validate(
                pickup("DeliveryPickupReached", 4, json.createObjectNode())));
    }

    private static DeliveryEnvelope pickupStart(int version, tools.jackson.databind.JsonNode payload) {
        return pickup("DeliveryPickupStarted", version, payload);
    }

    private static DeliveryEnvelope pickup(
            String type, int version, tools.jackson.databind.JsonNode payload) {
        return new DeliveryEnvelope(randomUUID(), type, 1,
                new DeliveryEnvelope.Aggregate("Delivery", randomUUID(), version), NOW, randomUUID(), payload);
    }
}

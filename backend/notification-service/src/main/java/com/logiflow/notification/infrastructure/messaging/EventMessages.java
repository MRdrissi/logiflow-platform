package com.logiflow.notification.infrastructure.messaging;

import com.logiflow.notification.domain.model.DeliveryEvent;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

// Reads only the fields used by the notifications (messaging contract v1). The exceptions
// never quote a value: they are logged.
public final class EventMessages {

    private EventMessages() {
    }

    public static DeliveryEvent delivery(MessageEnvelope message) {

        require(message, "Delivery");

        var body = message.payload();
        String reference = null;
        String clientId = null;
        Instant dropOffEndAt = null;
        UUID driverId = null;
        UUID previousDriverId = null;
        String operation = null;
        Instant estimatedArrivalAt = null;

        switch (message.type()) {
            case "DeliveryCreated" -> {
                if (message.aggregate().version() != 1) throw invalid();
                reference = text(body, "reference");
                clientId = body.hasNonNull("clientId") ? text(body, "clientId") : null;
                dropOffEndAt = instant(body.path("destination").path("timeWindow"), "endAt");
            }
            case "DeliveryCancelled" -> { }
            case "DeliveryReassigned" -> {
                driverId = id(body, "driverId");
                previousDriverId = id(body, "previousDriverId");
            }
            case "DeliveryResumed" -> {
                driverId = id(body, "driverId");
                previousDriverId = id(body, "previousDriverId");
                estimatedArrivalAt = instant(body, "estimatedArrivalAt");
            }
            case "DeliveryAttemptFailed" -> {
                driverId = id(body, "driverId");
                operation = text(body, "operation");
            }
            case "DeliveryAssigned", "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                 "DeliveryDropOffStarted", "DeliveryDropOffReached", "DeliveryRecipientVerified",
                 "DeliveryCompleted", "DeliveryInterrupted", "DeliveryReturnRequired",
                 "DeliveryReturnStarted", "DeliveryReturnReached", "DeliveryReturned", "DeliveryFailed" ->
                    driverId = id(body, "driverId");
            default -> throw invalid();
        }

        return new DeliveryEvent(message.aggregate().id(), message.aggregate().version(), message.type(),
                reference, clientId, dropOffEndAt, driverId, previousDriverId, operation, estimatedArrivalAt);
    }

    public static void require(MessageEnvelope message, String aggregateType) {
        if (message.schemaVersion() != 1 || !aggregateType.equals(message.aggregate().type())) {
            throw invalid();
        }
    }

    public static String text(JsonNode body, String field) {
        var value = body.path(field);
        if (!value.isString() || value.stringValue().isBlank()) throw invalid();
        return value.stringValue();
    }

    public static UUID id(JsonNode body, String field) {
        try {
            return UUID.fromString(text(body, field));
        } catch (IllegalArgumentException exception) {
            throw invalid();
        }
    }

    private static Instant instant(JsonNode body, String field) {
        try {
            return Instant.parse(text(body, field));
        } catch (DateTimeParseException exception) {
            throw invalid();
        }
    }

    public static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid event message");
    }
}

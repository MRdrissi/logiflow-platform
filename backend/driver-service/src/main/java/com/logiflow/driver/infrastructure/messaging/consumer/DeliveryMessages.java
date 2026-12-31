package com.logiflow.driver.infrastructure.messaging.consumer;

import com.logiflow.driver.domain.model.mission.Mission.Stop;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

final class DeliveryMessages {
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private DeliveryMessages() {}

    static void validate(DeliveryEnvelope event) {
        int version = event.aggregate().version();
        if (event.schemaVersion() != 1 || !"Delivery".equals(event.aggregate().type())) {
            throw invalid();
        }
        switch (event.type()) {
            case "DeliveryCreated" -> {
                if (version != 1) throw invalid();
                job(event);
            }
            case "DeliveryAssigned", "DeliveryReassigned", "DeliveryResumed" -> {
                boolean first = "DeliveryAssigned".equals(event.type());
                // A resumption follows the collection and the interruption.
                int earliest = "DeliveryResumed".equals(event.type()) ? 7 : 3;
                if (first ? version != 2 : version < earliest) throw invalid();
                id(event, "driverId");
                id(event, "routeId");
                if (!first) {
                    id(event, "previousDriverId");
                    id(event, "previousRouteId");
                }
            }
            case "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                 "DeliveryDropOffStarted", "DeliveryDropOffReached", "DeliveryRecipientVerified",
                 "DeliveryCompleted", "DeliveryInterrupted", "DeliveryReturnRequired",
                 "DeliveryReturnStarted", "DeliveryReturnReached", "DeliveryReturned", "DeliveryFailed" -> {
                int first = switch (event.type()) {
                    case "DeliveryPickupStarted" -> 3;
                    case "DeliveryPickupReached", "DeliveryInterrupted" -> 4;
                    case "DeliveryCollected" -> 5;
                    case "DeliveryDropOffStarted", "DeliveryFailed" -> 6;
                    case "DeliveryDropOffReached" -> 7;
                    case "DeliveryRecipientVerified", "DeliveryReturnRequired" -> 8;
                    case "DeliveryReturnReached" -> 10;
                    case "DeliveryReturned" -> 11;
                    default -> 9;
                };
                if (version < first) throw invalid();
                id(event, "driverId");
                id(event, "routeId");
            }
            case "DeliveryAttemptFailed" -> {
                String operation = text(event.payload(), "operation");
                var attempt = event.payload().path("attempt");
                int first = switch (operation) {
                    case "PICKUP" -> 5;
                    case "DROP_OFF" -> 8;
                    case "RETURN" -> 11;
                    default -> throw invalid();
                };
                // A return has no maximum.
                if (version < first || !attempt.isIntegralNumber() || attempt.intValue() < 1
                        || attempt.intValue() > 2 && !"RETURN".equals(operation)) {
                    throw invalid();
                }
                id(event, "driverId");
                id(event, "routeId");
            }
            case "DeliveryCancelled" -> {
                if (version < 2 || text(event.payload(), "reason").isBlank()) throw invalid();
            }
            default -> throw invalid();
        }
    }

    static DeliveryJob job(DeliveryEnvelope event) {
        JsonNode body = event.payload();
        JsonNode parcel = body.path("parcel");
        try {
            BigDecimal volume = positive(parcel, "lengthCm")
                    .multiply(positive(parcel, "widthCm"))
                    .multiply(positive(parcel, "heightCm")).movePointLeft(6);
            if (!parcel.path("fragile").isBoolean()) throw invalid();
            var load = new DeliveryJob.Load(text(parcel, "category"), positive(parcel, "weightKg"),
                    parcel.get("fragile").booleanValue(), volume);
            return new DeliveryJob(text(body, "reference"),
                    JSON.treeToValue(body.get("pickup"), Stop.class),
                    JSON.treeToValue(body.get("destination"), Stop.class), load);
        } catch (RuntimeException e) {
            throw invalid();
        }
    }

    static UUID id(DeliveryEnvelope event, String name) {
        String value = text(event.payload(), name);
        if (value.length() != 36) throw invalid();
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static BigDecimal positive(JsonNode object, String name) {
        var value = object.path(name);
        if (!value.isNumber() || value.decimalValue().signum() <= 0) throw invalid();
        return value.decimalValue();
    }

    private static String text(JsonNode object, String name) {
        var value = object.path(name);
        if (!value.isString()) throw invalid();
        return value.stringValue();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid delivery event");
    }
}

package com.logiflow.driver.infrastructure.messaging;

import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.transfer.Receipt;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Published format of the driver, mission and incident events (messaging contract v1, section 4).
@Component
class DriverMessageSerializer {

    private static final int SCHEMA_VERSION = 1;
    private static final String AGGREGATE_TYPE = "Driver";
    private static final String MISSION_TYPE = "Mission";
    private static final String INCIDENT_TYPE = "Incident";

    // Version 1 is the assignment.
    private static final int ACKNOWLEDGED_VERSION = 2;
    private static final int PICKUP_REQUESTED_VERSION = 3;
    private static final int DROP_OFF_REQUESTED_VERSION = 4;
    // For the receiver of a transfer, the receipt replaces the departure to the pickup.
    private static final int TRANSFER_CONFIRMED_VERSION = 3;
    private static final int EXHAUSTED_VERSION = 5;
    private static final int RETURN_REQUESTED_VERSION = 6;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    // The API has no command ID: the message starts its own correlation.
    String serialize(
            UUID messageId, String type, Driver driver, String accountId, Instant occurredAt
    ) {

        return jsonMapper.writeValueAsString(new MessageEnvelope(
                messageId,
                type,
                SCHEMA_VERSION,
                new MessageEnvelope.Aggregate(AGGREGATE_TYPE, driver.id(), driver.version()),
                occurredAt,
                messageId,
                Payload.of(driver, accountId)
        ));
    }

    String serializeAcknowledgement(
            UUID messageId, UUID missionId, UUID deliveryId, UUID driverId, Instant acknowledgedAt
    ) {
        return jsonMapper.writeValueAsString(new MessageEnvelope(
                messageId,
                "DeliveryAcknowledged",
                SCHEMA_VERSION,
                new MessageEnvelope.Aggregate(MISSION_TYPE, missionId, ACKNOWLEDGED_VERSION),
                acknowledgedAt,
                messageId,
                new AcknowledgementPayload(deliveryId, driverId, acknowledgedAt)
        ));
    }

    String serializePickupRequest(
            UUID messageId, UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
            Instant requestedAt
    ) {
        return serializeMission("DeliveryPickupRequested", PICKUP_REQUESTED_VERSION,
                messageId, missionId, new MissionPayload(deliveryId, driverId, routeId), requestedAt);
    }

    String serializeDropOffRequest(
            UUID messageId, UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
            Instant requestedAt
    ) {
        return serializeMission("DeliveryDropOffRequested", DROP_OFF_REQUESTED_VERSION,
                messageId, missionId, new MissionPayload(deliveryId, driverId, routeId), requestedAt);
    }

    String serializeTransfer(
            UUID messageId, UUID deliveryId, Receipt receipt, Instant receivedAt
    ) {
        return jsonMapper.writeValueAsString(new MessageEnvelope(
                messageId,
                "DeliveryTransferConfirmed",
                SCHEMA_VERSION,
                new MessageEnvelope.Aggregate(
                        MISSION_TYPE, receipt.missionId(), TRANSFER_CONFIRMED_VERSION),
                receivedAt,
                messageId,
                new TransferPayload(deliveryId, receipt.previousDriverId(), receipt.previousRouteId(),
                        receipt.driverId(), receipt.routeId(), receipt.estimatedArrivalAt())
        ));
    }

    String serializeExhaustion(
            UUID messageId, UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
            Instant occurredAt
    ) {
        return serializeMission("DeliveryAttemptsExhausted", EXHAUSTED_VERSION,
                messageId, missionId, new MissionPayload(deliveryId, driverId, routeId), occurredAt);
    }

    String serializeReturnRequest(
            UUID messageId, UUID missionId, UUID deliveryId, UUID driverId, UUID routeId,
            Instant requestedAt
    ) {
        return serializeMission("DeliveryReturnRequested", RETURN_REQUESTED_VERSION,
                messageId, missionId, new MissionPayload(deliveryId, driverId, routeId), requestedAt);
    }

    private String serializeMission(
            String type, int version, UUID messageId, UUID missionId,
            MissionPayload payload, Instant occurredAt
    ) {
        return jsonMapper.writeValueAsString(new MessageEnvelope(
                messageId,
                type,
                SCHEMA_VERSION,
                new MessageEnvelope.Aggregate(MISSION_TYPE, missionId, version),
                occurredAt,
                messageId,
                payload
        ));
    }

    // The description and the position stay in this service: they may be personal data.
    String serializeIncident(UUID messageId, Incident incident) {
        return jsonMapper.writeValueAsString(new MessageEnvelope(
                messageId,
                "IncidentReported",
                SCHEMA_VERSION,
                new MessageEnvelope.Aggregate(INCIDENT_TYPE, incident.id(), 1),
                incident.reportedAt(),
                messageId,
                new IncidentPayload(incident.reference(), incident.scope(), incident.reason(),
                        incident.reportedBy().driverId(), incident.route().id(),
                        incident.operations().stream().map(operation -> new IncidentDelivery(
                                operation.deliveryId(), operation.parcelOnBoard())).toList())
        ));
    }

    private record IncidentPayload(
            String reference, IncidentScope scope, IncidentReason reason,
            UUID driverId, UUID routeId, List<IncidentDelivery> deliveries
    ) {
    }

    private record IncidentDelivery(UUID deliveryId, boolean parcelOnBoard) {
    }

    private record MissionPayload(UUID deliveryId, UUID driverId, UUID routeId) {
    }

    private record TransferPayload(
            UUID deliveryId, UUID previousDriverId, UUID previousRouteId,
            UUID driverId, UUID routeId, Instant estimatedArrivalAt
    ) {
    }

    private record AcknowledgementPayload(
            UUID deliveryId, UUID driverId, Instant acknowledgedAt
    ) {
    }

    // Every driver event carries the complete state, so the latest version is always enough.
    // The account ID is the subject of the driver's token. The email and the account status
    // are never published.
    private record Payload(
            String accountId,
            String firstName,
            String lastName,
            String phoneNumber,
            Depot depot,
            VehiclePayload vehicle,
            Availability availability,
            Instant shiftStartedAt
    ) {

        static Payload of(Driver driver, String accountId) {

            Vehicle vehicle = driver.vehicle();

            return new Payload(
                    accountId,
                    driver.identity().firstName(),
                    driver.identity().lastName(),
                    driver.identity().phoneNumber(),
                    driver.depot(),
                    new VehiclePayload(vehicle.type(), vehicle.brand(), vehicle.model(),
                            vehicle.registrationNumber(),
                            Vehicle.MAX_WEIGHT_KG, Vehicle.MAX_VOLUME_M3),
                    driver.availability(),
                    driver.shiftStartedAt());
        }
    }

    private record VehiclePayload(
            VehicleType type, String brand, String model, String registrationNumber,
            BigDecimal maxWeightKg, BigDecimal maxVolumeM3
    ) {
    }
}

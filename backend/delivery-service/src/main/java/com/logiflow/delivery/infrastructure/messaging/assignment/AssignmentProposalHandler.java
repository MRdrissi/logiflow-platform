package com.logiflow.delivery.infrastructure.messaging.assignment;

import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.FailAttempt;
import com.logiflow.delivery.domain.command.FailDelivery;
import com.logiflow.delivery.domain.command.InterruptDelivery;
import com.logiflow.delivery.domain.command.ReassignDelivery;
import com.logiflow.delivery.domain.command.RequireReturn;
import com.logiflow.delivery.domain.command.ResumeDelivery;
import com.logiflow.delivery.domain.command.StartDropOff;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.command.StartReturn;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.DriverContact;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DriverContactStore;
import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;
import com.logiflow.delivery.infrastructure.messaging.consumer.MessageHandler;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "logiflow.assignment.enabled", havingValue = "true")
public class AssignmentProposalHandler implements MessageHandler {
    private static final Set<String> PROFILES = Set.of(
            "DriverCreated", "DriverUpdated", "DriverAvailabilityChanged");
    private final DeliveryEventStore store;
    private final DriverContactStore contacts;
    private final Clock clock;

    public AssignmentProposalHandler(DeliveryEventStore store, DriverContactStore contacts, Clock clock) {
        this.store = store;
        this.contacts = contacts;
        this.clock = clock;
    }

    @Override
    public String queue() {
        return "LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q";
    }

    @Override
    public String subscriber() {
        return "DELIVERY_SERVICE";
    }

    @Override
    public void handle(MessageEnvelope event) {
        var aggregate = event.aggregate();
        if (event.schemaVersion() != 1) throw invalid();
        if ("DeliveryAcknowledged".equals(event.type())) {
            // Acknowledgement changes only the mission, never the delivery version.
            if (!"Mission".equals(aggregate.type()) || aggregate.version() != 2) throw invalid();
            id(event, "deliveryId");
            id(event, "driverId");
            if (!event.occurredAt().equals(instant(event, "acknowledgedAt"))) throw invalid();
            return;
        }
        if ("DeliveryPickupRequested".equals(event.type())) {
            if (!"Mission".equals(aggregate.type()) || aggregate.version() != 3) throw invalid();
            startPickup(event);
            return;
        }
        if ("DeliveryDropOffRequested".equals(event.type())) {
            if (!"Mission".equals(aggregate.type()) || aggregate.version() != 4) throw invalid();
            startDropOff(event);
            return;
        }
        if ("DeliveryTransferConfirmed".equals(event.type())) {
            if (!"Mission".equals(aggregate.type()) || aggregate.version() != 3) throw invalid();
            resume(event);
            return;
        }
        if ("DeliveryAttemptsExhausted".equals(event.type())) {
            if (!"Mission".equals(aggregate.type()) || aggregate.version() != 5) throw invalid();
            closeOrReturn(event);
            return;
        }
        if ("DeliveryReturnRequested".equals(event.type())) {
            if (!"Mission".equals(aggregate.type()) || aggregate.version() != 6) throw invalid();
            startReturn(event);
            return;
        }
        if ("IncidentReported".equals(event.type())) {
            if (!"Incident".equals(aggregate.type()) || aggregate.version() != 1) throw invalid();
            checkIncident(event);
            switch (text(event.payload(), "reason")) {
                case "VEHICLE_BREAKDOWN" -> interruptAll(event);
                case "SENDER_UNAVAILABLE", "RECIPIENT_UNAVAILABLE", "PARCEL_REFUSED",
                     "PARCEL_NOT_COMPLIANT", "HANDOVER_FAILED" -> missed(event);
                // OTHER is only reported.
                default -> { }
            }
            return;
        }
        if ("RouteUpdated".equals(event.type())) {
            // For the tracking service only: the assignments have their own events.
            if (!"Route".equals(aggregate.type())) throw invalid();
            return;
        }
        if (PROFILES.contains(event.type()) && "Driver".equals(aggregate.type())) {
            // Only the contact and the account are kept, never the rest of the profile.
            var body = event.payload();
            var vehicle = body.path("vehicle");
            if (!body.path("depot").isObject()) throw invalid();
            contacts.save(new DriverContact(aggregate.id(), aggregate.version(),
                    text(body, "firstName"), text(body, "lastName"), text(body, "phoneNumber"),
                    text(vehicle, "brand"), text(vehicle, "model"),
                    body.hasNonNull("accountId") ? text(body, "accountId") : null));
            return;
        }
        if ("DeliveryReassignmentProposed".equals(event.type())) {
            if (!"Delivery".equals(aggregate.type()) || aggregate.version() < 2) throw invalid();
            reassign(event);
            return;
        }
        if ("DeliveryTransferPlanned".equals(event.type())
                || "DeliveryReplacementNotFound".equals(event.type())) {
            // For the Notification Service. The delivery changes only when the parcel is received.
            if (!"Delivery".equals(aggregate.type()) || aggregate.version() < 2) throw invalid();
            id(event, "driverId");
            id(event, "routeId");
            return;
        }
        if (!"DeliveryAssignmentProposed".equals(event.type())
                || !"Delivery".equals(aggregate.type()) || aggregate.version() != 1) {
            throw invalid();
        }

        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        var delivery = store.load(aggregate.id()).orElseThrow(AssignmentProposalHandler::invalid);
        // A cancellation or another proposal may have won. No second event on redelivery.
        if (delivery.status() != DeliveryStatus.REQUESTED || delivery.version() != 1) return;

        var command = new AssignDelivery(event.correlationId(), delivery.id(), 1, assignment);
        // If cancellation races this append, a version conflict rolls back the dequeue.
        // The next attempt reloads the authoritative aggregate.
        store.append(delivery.assign(command, UUID.randomUUID(), clock.instant()));
    }

    // The driver service has checked the shift, the acknowledgement and the rank.
    private void startPickup(MessageEnvelope event) {
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        var delivery = store.load(id(event, "deliveryId")).orElseThrow(AssignmentProposalHandler::invalid);
        // A cancellation or a reassignment saved first wins, and its own event tells the driver.
        // A repeated request finds the pickup already started.
        if (!delivery.awaitsDeparture() || delivery.attemptsExhausted()
                || !assignment.equals(delivery.assignment())) return;

        var command = new StartPickup(
                event.correlationId(), delivery.id(), delivery.version(), assignment);
        // As above, a cancellation saved during this append is seen by the next attempt.
        store.append(delivery.startPickup(command, UUID.randomUUID(), clock.instant()));
    }

    // The driver service has checked that the drop-off is the next stop.
    private void startDropOff(MessageEnvelope event) {
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        var delivery = store.load(id(event, "deliveryId")).orElseThrow(AssignmentProposalHandler::invalid);
        // A repeated request finds the drop-off already started. An interruption or another
        // driver saved first wins.
        if (delivery.step() != ExecutionStep.COLLECTED || delivery.interrupted()
                || delivery.attemptsExhausted()
                || !assignment.equals(delivery.assignment())) return;

        var command = new StartDropOff(
                event.correlationId(), delivery.id(), delivery.version(), assignment);
        store.append(delivery.startDropOff(command, UUID.randomUUID(), clock.instant()));
    }

    // The driver of a broken down vehicle can no longer execute the deliveries in progress.
    // The aggregate decides, not the report: the parcel may have been collected meanwhile.
    // A delivery not started needs no interruption, only another driver.
    private void interruptAll(MessageEnvelope event) {
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        for (var reported : event.payload().path("deliveries")) {
            var delivery = store.load(id(reported, "deliveryId"))
                    .orElseThrow(AssignmentProposalHandler::invalid);
            if (delivery.step() == null || delivery.interrupted()
                    || !assignment.equals(delivery.assignment())) continue;

            var command = new InterruptDelivery(
                    event.correlationId(), delivery.id(), delivery.version(), assignment);
            store.append(delivery.interrupt(command, UUID.randomUUID(), clock.instant()));
        }
    }

    // No other attempt is possible. A collected parcel must go back to its sender before
    // the delivery can be closed.
    private void closeOrReturn(MessageEnvelope event) {
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        var delivery = store.load(id(event, "deliveryId")).orElseThrow(AssignmentProposalHandler::invalid);
        if (!assignment.equals(delivery.assignment())) return;
        if (delivery.closable()) {
            var command = new FailDelivery(
                    event.correlationId(), delivery.id(), delivery.version(), assignment);
            store.append(delivery.fail(command, UUID.randomUUID(), clock.instant()));
        } else if (delivery.undeliverable()) {
            requireReturn(event, delivery);
        }
    }

    private void requireReturn(MessageEnvelope event, Delivery delivery) {
        var command = new RequireReturn(
                event.correlationId(), delivery.id(), delivery.version(), delivery.assignment());
        store.append(delivery.requireReturn(command, UUID.randomUUID(), clock.instant()));
    }

    // The driver service has checked that the return is the next stop.
    private void startReturn(MessageEnvelope event) {
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        var delivery = store.load(id(event, "deliveryId")).orElseThrow(AssignmentProposalHandler::invalid);
        if (delivery.step() != ExecutionStep.RETURN_REQUIRED || delivery.interrupted()
                || !assignment.equals(delivery.assignment())) return;
        var command = new StartReturn(
                event.correlationId(), delivery.id(), delivery.version(), assignment);
        store.append(delivery.startReturn(command, UUID.randomUUID(), clock.instant()));
    }

    // The operation did not take place. The driver may have been let in meanwhile, may have
    // reported twice or may not have arrived: the current step decides. During a transfer
    // between two drivers, the delivery is interrupted and nothing is decided.
    private void missed(MessageEnvelope event) {
        String reason = text(event.payload(), "reason");
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        for (var reported : event.payload().path("deliveries")) {
            var delivery = store.load(id(reported, "deliveryId"))
                    .orElseThrow(AssignmentProposalHandler::invalid);
            var operation = delivery.arrivedFor();
            if (operation == null || !assignment.equals(delivery.assignment())) continue;
            boolean retried = switch (operation) {
                // A failed attempt, not a closure: a driver cannot force a failure.
                case PICKUP -> !Set.of("RECIPIENT_UNAVAILABLE", "PARCEL_REFUSED").contains(reason);
                case DROP_OFF -> "RECIPIENT_UNAVAILABLE".equals(reason);
                // The sender must take the parcel back.
                case RETURN -> !"RECIPIENT_UNAVAILABLE".equals(reason);
            };
            if (!retried) {
                // Without an absence, another visit to the recipient would change nothing.
                if (operation == DeliveryOperation.DROP_OFF && !"SENDER_UNAVAILABLE".equals(reason)) {
                    requireReturn(event, delivery);
                }
                continue;
            }
            var command = new FailAttempt(
                    event.correlationId(), delivery.id(), delivery.version(), assignment, operation);
            store.append(delivery.failAttempt(command, UUID.randomUUID(), clock.instant()));
        }
    }

    // Replaces the driver of a delivery whose parcel is not collected yet.
    private void reassign(MessageEnvelope event) {
        var previous = new DeliveryAssignment(
                id(event, "previousDriverId"), id(event, "previousRouteId"));
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        if (previous.driverId().equals(assignment.driverId())) throw invalid();
        var delivery = store.load(event.aggregate().id()).orElseThrow(AssignmentProposalHandler::invalid);
        // A cancellation, a collection or another replacement saved first wins, and its own
        // event tells the driver service.
        if (!previous.equals(delivery.assignment())
                || (delivery.status() != DeliveryStatus.SCHEDULED
                && delivery.status() != DeliveryStatus.PICKING_UP)) return;

        var command = new ReassignDelivery(
                event.correlationId(), delivery.id(), delivery.version(), assignment);
        store.append(delivery.reassign(command, UUID.randomUUID(), clock.instant()));
    }

    // The driver service has saved both confirmations: the parcel is with the new driver.
    private void resume(MessageEnvelope event) {
        var previous = new DeliveryAssignment(
                id(event, "previousDriverId"), id(event, "previousRouteId"));
        var assignment = new DeliveryAssignment(id(event, "driverId"), id(event, "routeId"));
        var arrival = instant(event, "estimatedArrivalAt");
        if (previous.driverId().equals(assignment.driverId())) throw invalid();
        var delivery = store.load(id(event, "deliveryId")).orElseThrow(AssignmentProposalHandler::invalid);
        // A repeated message finds the delivery already with the new driver.
        if (!delivery.interrupted() || delivery.status() != DeliveryStatus.IN_TRANSIT
                || !previous.equals(delivery.assignment())) return;

        var command = new ResumeDelivery(event.correlationId(), delivery.id(), delivery.version(),
                previous, assignment, arrival);
        store.append(delivery.resume(command, UUID.randomUUID(), clock.instant()));
    }

    private static void checkIncident(MessageEnvelope event) {
        var body = event.payload();
        text(body, "reference");
        text(body, "scope");
        text(body, "reason");
        id(body, "driverId");
        id(body, "routeId");
        var deliveries = body.path("deliveries");
        if (!deliveries.isArray() || deliveries.isEmpty()) throw invalid();
        for (var delivery : deliveries) {
            id(delivery, "deliveryId");
            if (!delivery.path("parcelOnBoard").isBoolean()) throw invalid();
        }
    }

    private static String text(JsonNode body, String field) {
        var value = body.path(field);
        if (!value.isString() || value.stringValue().isBlank()) throw invalid();
        return value.stringValue().strip();
    }

    private static Instant instant(MessageEnvelope message, String field) {
        var value = message.payload().path(field);
        if (!value.isString()) throw invalid();
        try {
            return Instant.parse(value.stringValue());
        } catch (DateTimeParseException e) {
            throw invalid();
        }
    }

    private static UUID id(MessageEnvelope message, String field) {
        return id(message.payload(), field);
    }

    private static UUID id(JsonNode body, String field) {
        var value = body.path(field);
        if (!value.isString() || value.stringValue().length() != 36) throw invalid();
        try {
            return UUID.fromString(value.stringValue());
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid driver queue message");
    }
}

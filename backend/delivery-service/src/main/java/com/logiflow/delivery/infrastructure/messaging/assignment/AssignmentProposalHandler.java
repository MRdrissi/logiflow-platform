package com.logiflow.delivery.infrastructure.messaging.assignment;

import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;
import com.logiflow.delivery.infrastructure.messaging.consumer.MessageHandler;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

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
    private final Clock clock;

    public AssignmentProposalHandler(DeliveryEventStore store, Clock clock) {
        this.store = store;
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
            var at = event.payload().path("acknowledgedAt");
            if (!at.isString()) throw invalid();
            try {
                if (!event.occurredAt().equals(Instant.parse(at.stringValue()))) throw invalid();
            } catch (DateTimeParseException e) {
                throw invalid();
            }
            return;
        }
        if (PROFILES.contains(event.type()) && "Driver".equals(aggregate.type())) {
            // Delivery does not maintain a second copy of driver profiles.
            var body = event.payload();
            if (!body.path("depot").isObject() || !body.path("vehicle").isObject()
                    || !body.path("firstName").isString() || !body.path("lastName").isString()
                    || !body.path("phoneNumber").isString()) throw invalid();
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

    private static UUID id(MessageEnvelope message, String field) {
        var value = message.payload().path(field);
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

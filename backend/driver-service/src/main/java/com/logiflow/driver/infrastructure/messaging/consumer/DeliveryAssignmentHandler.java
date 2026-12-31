package com.logiflow.driver.infrastructure.messaging.consumer;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;
import com.logiflow.driver.infrastructure.messaging.assignment.AssignmentProposer;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

import static com.logiflow.driver.infrastructure.messaging.consumer.DeliveryMessages.id;

@Component
@ConditionalOnProperty(name = "logiflow.assignment.enabled", havingValue = "true")
public class DeliveryAssignmentHandler implements MessageHandler {
    private final AssignmentStore store;
    private final AssignmentProposer proposer;
    private final DriverActivityHandler activity;
    private final MissionEvents events;
    private final Clock clock;

    public DeliveryAssignmentHandler(
            AssignmentStore store, AssignmentProposer proposer, DriverActivityHandler activity,
            MissionEvents events, Clock clock
    ) {
        this.store = store;
        this.proposer = proposer;
        this.activity = activity;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public String queue() {
        return "LOGIFLOW_MESSAGING.DELIVERY_EVENTS_Q";
    }

    @Override
    public String subscriber() {
        return "DRIVER_SERVICE";
    }

    @Override
    public void handle(DeliveryEnvelope event) {
        DeliveryMessages.validate(event);
        UUID delivery = event.aggregate().id();
        int last = store.lock(delivery);
        int version = event.aggregate().version();
        if (version <= last) return;
        if (version > last + 1) {
            store.buffer(event);
            return;
        }
        DeliveryEnvelope current = event;
        while (current != null) {
            apply(current);
            int applied = current.aggregate().version();
            store.advance(delivery, applied);
            current = store.buffered(delivery, applied + 1).orElse(null);
        }
    }

    private void apply(DeliveryEnvelope event) {
        UUID delivery = event.aggregate().id();
        switch (event.type()) {
            case "DeliveryCreated" -> propose(event, delivery);
            case "DeliveryCancelled" -> store.cancel(delivery, event.occurredAt())
                    .ifPresent(activity::routeEnded);
            case "DeliveryPickupStarted" -> store.startPickup(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryPickupReached" -> store.reachPickup(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryCollected" -> store.collect(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryDropOffStarted" -> store.startDropOff(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryDropOffReached" -> store.reachDropOff(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            // The parcel stays on board until the handover: only the version advances.
            case "DeliveryRecipientVerified" -> { }
            case "DeliveryCompleted" -> store.complete(delivery,
                            id(event, "driverId"), id(event, "routeId"), event.occurredAt())
                    .ifPresent(activity::routeEnded);
            case "DeliveryAttemptFailed" -> store.failAttempt(delivery,
                            id(event, "driverId"), id(event, "routeId"),
                            StopType.valueOf(event.payload().get("operation").stringValue()),
                            event.payload().get("attempt").intValue(), event.occurredAt())
                    .ifPresent(mission -> events.attemptsExhausted(mission, delivery,
                            id(event, "driverId"), id(event, "routeId"), event.occurredAt()));
            case "DeliveryReturnRequired" -> store.requireReturn(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryReturnStarted" -> store.startReturn(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryReturnReached" -> store.reachReturn(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryReturned" -> store.completeReturn(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryFailed" -> store.fail(delivery,
                            id(event, "driverId"), id(event, "routeId"), event.occurredAt())
                    .ifPresent(activity::routeEnded);
            case "DeliveryInterrupted" -> interrupt(event, delivery);
            case "DeliveryResumed" -> store.resume(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryAssigned", "DeliveryReassigned" -> {
                if ("DeliveryReassigned".equals(event.type())) {
                    store.reassign(delivery, id(event, "previousDriverId"),
                            id(event, "previousRouteId"), id(event, "driverId"), event.occurredAt())
                            .ifPresent(activity::routeEnded);
                }
                store.confirm(delivery, id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            }
            default -> throw new IllegalArgumentException("Unsupported delivery event");
        }
    }

    private void interrupt(DeliveryEnvelope event, UUID delivery) {
        store.interrupt(delivery, id(event, "driverId"), id(event, "routeId"), event.occurredAt());
        // Without another driver, the delivery stays interrupted and AssignmentRetry tries again.
        if (!store.hasFuture(delivery)) {
            store.pending(delivery).ifPresent(
                    waiting -> proposer.propose(delivery, waiting.correlation(), waiting.job()));
        }
    }

    private void propose(DeliveryEnvelope event, UUID delivery) {
        var job = DeliveryMessages.job(event);
        store.remember(delivery, event.correlationId(), job, clock.instant());
        // Without a driver, the delivery stays pending and AssignmentRetry tries again.
        if (!store.hasFuture(delivery)) {
            proposer.propose(delivery, event.correlationId(), job);
        }
    }
}

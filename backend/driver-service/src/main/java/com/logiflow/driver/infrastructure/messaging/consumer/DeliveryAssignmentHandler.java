package com.logiflow.driver.infrastructure.messaging.consumer;

import com.logiflow.driver.domain.service.assignment.DriverSelection;
import com.logiflow.driver.infrastructure.messaging.AssignmentPublisher;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;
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
    private final DriverSelection strategy;
    private final AssignmentPublisher publisher;
    private final Clock clock;

    public DeliveryAssignmentHandler(AssignmentStore store, DriverSelection strategy,
                                     AssignmentPublisher publisher, Clock clock) {
        this.store = store;
        this.strategy = strategy;
        this.publisher = publisher;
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
            case "DeliveryCancelled" -> store.cancel(delivery, event.occurredAt());
            case "DeliveryPickupStarted" -> store.startPickup(delivery,
                    id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            case "DeliveryAssigned", "DeliveryReassigned" -> {
                if ("DeliveryReassigned".equals(event.type())) {
                    store.reassign(delivery, id(event, "previousDriverId"),
                            id(event, "previousRouteId"), event.occurredAt());
                }
                store.confirm(delivery, id(event, "driverId"), id(event, "routeId"), event.occurredAt());
            }
            default -> throw new IllegalArgumentException("Unsupported delivery event");
        }
    }

    private void propose(DeliveryEnvelope event, UUID delivery) {
        var job = DeliveryMessages.job(event);
        store.remember(delivery, event.correlationId(), job);
        if (store.hasFuture(delivery)) return;

        var candidates = store.candidates(job);
        var now = clock.instant();
        strategy.select(job, candidates, now).ifPresent(driver -> {
            var route = store.route(driver, job.routeDate(), null);
            store.reserve(delivery, route.id());
            publisher.propose(delivery, event.correlationId(), driver, route.id(), now);
        });
    }
}

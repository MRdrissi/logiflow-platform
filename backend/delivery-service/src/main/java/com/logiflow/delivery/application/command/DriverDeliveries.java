package com.logiflow.delivery.application.command;

import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryPickupReached;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DriverContactStore;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Loads a delivery for the driver in charge of it.
@Component
class DriverDeliveries {

    private final DeliveryEventStore store;
    private final DriverContactStore drivers;

    DriverDeliveries(DeliveryEventStore store, DriverContactStore drivers) {
        this.store = store;
        this.drivers = drivers;
    }

    record Execution(Delivery delivery, List<DeliveryEvent> events) {

        // Null when the driver in charge has not recorded the step. The steps of a
        // previous driver or of a failed attempt do not count.
        Instant timeOf(Class<? extends DeliveryEvent> type) {
            Instant found = null;
            for (DeliveryEvent event : events) {
                if (event instanceof DeliveryReassigned || event instanceof DeliveryResumed
                        || event instanceof DeliveryAttemptFailed failed && !survives(type, failed)) {
                    found = null;
                } else if (type.isInstance(event)) {
                    found = event.metadata().occurredAt();
                }
            }
            return found;
        }

        // The pickup stays done after a failed drop-off.
        private static boolean survives(Class<? extends DeliveryEvent> type, DeliveryAttemptFailed failed) {
            return failed.operation() == DeliveryOperation.DROP_OFF
                    && (type == DeliveryPickupReached.class || type == DeliveryCollected.class);
        }
    }

    // A delivery of another driver stays unknown to the caller.
    Execution load(String accountId, UUID deliveryId) {

        Execution execution = loadOrDelivered(accountId, deliveryId);

        if (execution.delivery().assignment() == null) {
            throw new DeliveryNotFoundException(deliveryId);
        }

        return execution;
    }

    // The handover clears the assignment: only its event still names the driver, who may
    // repeat the confirmation after a lost response.
    Execution loadOrDelivered(String accountId, UUID deliveryId) {

        UUID driverId = drivers.findDriverId(accountId)
                .orElseThrow(() -> new DeliveryNotFoundException(deliveryId));
        List<DeliveryEvent> events = store.loadEvents(deliveryId);

        if (events.isEmpty()) {
            throw new DeliveryNotFoundException(deliveryId);
        }

        Delivery delivery = Delivery.rehydrate(events);

        DeliveryAssignment assignment = events.get(events.size() - 1) instanceof DeliveryCompleted completed
                ? completed.assignment() : delivery.assignment();

        if (assignment == null || !assignment.driverId().equals(driverId)) {
            throw new DeliveryNotFoundException(deliveryId);
        }

        return new Execution(delivery, events);
    }
}

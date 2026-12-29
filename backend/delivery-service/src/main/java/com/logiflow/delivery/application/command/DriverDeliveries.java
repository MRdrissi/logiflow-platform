package com.logiflow.delivery.application.command;

import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.model.entities.Delivery;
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

        // Null when the step is not recorded.
        Instant timeOf(Class<? extends DeliveryEvent> type) {
            return events.stream().filter(type::isInstance)
                    .map(event -> event.metadata().occurredAt())
                    .findFirst().orElse(null);
        }
    }

    // A delivery of another driver stays unknown to the caller.
    Execution load(String accountId, UUID deliveryId) {

        UUID driverId = drivers.findDriverId(accountId)
                .orElseThrow(() -> new DeliveryNotFoundException(deliveryId));
        List<DeliveryEvent> events = store.loadEvents(deliveryId);

        if (events.isEmpty()) {
            throw new DeliveryNotFoundException(deliveryId);
        }

        Delivery delivery = Delivery.rehydrate(events);

        if (delivery.assignment() == null || !delivery.assignment().driverId().equals(driverId)) {
            throw new DeliveryNotFoundException(deliveryId);
        }

        return new Execution(delivery, events);
    }
}

package com.logiflow.delivery.domain.repository;

import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.model.entities.Delivery;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeliveryEventStore {

    void append(DeliveryEvent event);

    List<DeliveryEvent> loadEvents(UUID deliveryId);

    default Optional<Delivery> load(UUID deliveryId) {

        List<DeliveryEvent> events = loadEvents(deliveryId);

        if (events.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(
                Delivery.rehydrate(events)
        );
    }

    List<DeliveryEvent> loadEventsThroughVersion(
            UUID deliveryId,
            int version
    );

    default Optional<Delivery> loadAtVersion(
            UUID deliveryId,
            int version
    ) {

        if (version < 1) {
            throw new IllegalArgumentException(
                    "Version must be strictly positive"
            );
        }

        List<DeliveryEvent> events =
                loadEventsThroughVersion(deliveryId, version);

        if (events.isEmpty()) {
            return Optional.empty();
        }

        Delivery delivery = Delivery.rehydrate(events);

        if (delivery.version() != version) {
            return Optional.empty();
        }

        return Optional.of(delivery);
    }
}
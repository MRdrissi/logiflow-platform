package com.logiflow.delivery.domain.repository;

import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.model.Delivery;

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
}
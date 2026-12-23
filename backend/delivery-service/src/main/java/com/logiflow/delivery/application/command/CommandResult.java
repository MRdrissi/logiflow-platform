package com.logiflow.delivery.application.command;

import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.model.entities.Delivery;

import java.util.Optional;

public record CommandResult(
        Delivery delivery,
        Optional<DeliveryEvent> newEvent
) {

    public boolean replayed() {
        return newEvent.isEmpty();
    }
}
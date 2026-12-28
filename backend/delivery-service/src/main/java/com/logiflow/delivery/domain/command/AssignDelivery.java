package com.logiflow.delivery.domain.command;

import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.util.Objects;
import java.util.UUID;

public record AssignDelivery(
        UUID commandId,
        UUID deliveryId,
        int expectedVersion,
        DeliveryAssignment assignment
) {

    public AssignDelivery {
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(assignment, "assignment");
        if (expectedVersion < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
    }
}

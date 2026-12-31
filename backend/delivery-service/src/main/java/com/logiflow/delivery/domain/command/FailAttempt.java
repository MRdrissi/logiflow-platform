package com.logiflow.delivery.domain.command;

import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.util.Objects;
import java.util.UUID;

// Decided by the system after an absence reported by the driver.
public record FailAttempt(
        UUID commandId,
        UUID deliveryId,
        int expectedVersion,
        DeliveryAssignment assignment,
        DeliveryOperation operation
) {

    public FailAttempt {
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(assignment, "assignment");
        Objects.requireNonNull(operation, "operation");
        if (expectedVersion < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
    }
}

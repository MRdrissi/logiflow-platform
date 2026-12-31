package com.logiflow.delivery.domain.command;

import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

// Decided by the system once both drivers have confirmed the transfer of the parcel.
public record ResumeDelivery(
        UUID commandId,
        UUID deliveryId,
        int expectedVersion,
        DeliveryAssignment previousAssignment,
        DeliveryAssignment assignment,
        Instant estimatedArrivalAt
) {

    public ResumeDelivery {
        Objects.requireNonNull(commandId, "commandId");
        Objects.requireNonNull(deliveryId, "deliveryId");
        Objects.requireNonNull(previousAssignment, "previousAssignment");
        Objects.requireNonNull(assignment, "assignment");
        Objects.requireNonNull(estimatedArrivalAt, "estimatedArrivalAt");
        if (expectedVersion < 1) {
            throw new IllegalArgumentException("Expected version must be positive");
        }
    }
}

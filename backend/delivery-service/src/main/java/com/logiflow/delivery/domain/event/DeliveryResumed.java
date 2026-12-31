package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.time.Instant;
import java.util.Objects;

// The parcel changed hands after an interruption: another driver is now in charge of it.
public record DeliveryResumed(
        EventMetadata metadata,
        DeliveryAssignment previousAssignment,
        DeliveryAssignment assignment,
        // At the recipient, or at the sender when the parcel goes back. A forecast: the agreed
        // window does not change.
        Instant estimatedArrivalAt
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryResumed";

    public DeliveryResumed {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(previousAssignment, "previousAssignment");
        Objects.requireNonNull(assignment, "assignment");
        Objects.requireNonNull(estimatedArrivalAt, "estimatedArrivalAt");
        if (metadata.aggregateVersion() < 7) {
            throw new IllegalArgumentException("A resumption must follow a collection and an interruption");
        }
        if (previousAssignment.driverId().equals(assignment.driverId())) {
            throw new IllegalArgumentException("A resumption must change the driver");
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

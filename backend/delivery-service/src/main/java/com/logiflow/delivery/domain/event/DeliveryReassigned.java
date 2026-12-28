package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.util.Objects;

// Keep both assignments so replay can verify the source and identify the former route.
public record DeliveryReassigned(
        EventMetadata metadata,
        DeliveryAssignment previousAssignment,
        DeliveryAssignment assignment
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryReassigned";

    public DeliveryReassigned {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(previousAssignment, "previousAssignment");
        Objects.requireNonNull(assignment, "assignment");
        if (metadata.aggregateVersion() < 3) {
            throw new IllegalArgumentException("Reassignment must follow an assignment");
        }
        if (previousAssignment.equals(assignment)) {
            throw new IllegalArgumentException("Reassignment must change the driver or route");
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

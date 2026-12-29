package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.util.Objects;

// The driver left for the pickup. The client can no longer cancel.
public record DeliveryPickupStarted(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryPickupStarted";

    public DeliveryPickupStarted {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(assignment, "assignment");
        if (metadata.aggregateVersion() < 3) {
            throw new IllegalArgumentException("The pickup must follow an assignment");
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

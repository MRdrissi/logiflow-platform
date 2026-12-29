package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.util.Objects;

public record DeliveryAssigned(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryEvent {

    public static final String TYPE = "DeliveryAssigned";

    public DeliveryAssigned {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(assignment, "assignment");
        if (metadata.aggregateVersion() < 2) {
            throw new IllegalArgumentException("Assignment must follow delivery creation");
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

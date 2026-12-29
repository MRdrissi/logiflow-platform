package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The driver left for the pickup. The client can no longer cancel.
public record DeliveryPickupStarted(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryPickupStarted";

    public DeliveryPickupStarted {
        DeliveryExecutionEvent.validate(metadata, assignment, 3);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

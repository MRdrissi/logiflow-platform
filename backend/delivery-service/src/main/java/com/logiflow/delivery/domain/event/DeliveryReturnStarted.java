package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The driver left to give the parcel back to its sender.
public record DeliveryReturnStarted(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryReturnStarted";

    public DeliveryReturnStarted {
        DeliveryExecutionEvent.validate(metadata, assignment, 9);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

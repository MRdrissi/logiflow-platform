package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The driver arrived at the pickup. The parcel is not collected yet.
public record DeliveryPickupReached(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryPickupReached";

    public DeliveryPickupReached {
        DeliveryExecutionEvent.validate(metadata, assignment, 4);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

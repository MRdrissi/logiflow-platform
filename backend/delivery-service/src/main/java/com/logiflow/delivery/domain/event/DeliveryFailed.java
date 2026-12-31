package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The system closed a delivery that can no longer be made. A collected parcel was returned.
public record DeliveryFailed(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryFailed";

    public DeliveryFailed {
        DeliveryExecutionEvent.validate(metadata, assignment, 6);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

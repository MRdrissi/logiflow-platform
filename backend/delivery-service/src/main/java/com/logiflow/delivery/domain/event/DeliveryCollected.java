package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The driver has the parcel in hand and becomes responsible for it.
public record DeliveryCollected(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryCollected";

    public DeliveryCollected {
        DeliveryExecutionEvent.validate(metadata, assignment, 5);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

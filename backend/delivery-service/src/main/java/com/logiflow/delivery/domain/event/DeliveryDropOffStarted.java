package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The driver left for the drop-off with the parcel.
public record DeliveryDropOffStarted(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryDropOffStarted";

    public DeliveryDropOffStarted {
        DeliveryExecutionEvent.validate(metadata, assignment, 6);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

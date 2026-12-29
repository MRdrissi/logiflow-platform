package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The driver arrived at the drop-off. The parcel is not handed over yet.
public record DeliveryDropOffReached(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryDropOffReached";

    public DeliveryDropOffReached {
        DeliveryExecutionEvent.validate(metadata, assignment, 7);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

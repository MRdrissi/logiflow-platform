package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The driver arrived at the sender. The parcel is still on board.
public record DeliveryReturnReached(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryReturnReached";

    public DeliveryReturnReached {
        DeliveryExecutionEvent.validate(metadata, assignment, 10);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

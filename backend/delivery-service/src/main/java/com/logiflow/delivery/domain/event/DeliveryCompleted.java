package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The parcel was handed over to the recipient.
public record DeliveryCompleted(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryCompleted";

    public DeliveryCompleted {
        DeliveryExecutionEvent.validate(metadata, assignment, 8);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The system stopped the execution. The driver keeps any collected parcel.
public record DeliveryInterrupted(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryInterrupted";

    public DeliveryInterrupted {
        DeliveryExecutionEvent.validate(metadata, assignment, 4);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

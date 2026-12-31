package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The sender has the parcel back and gave the code. The system then closes the delivery.
public record DeliveryReturned(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryReturned";

    public DeliveryReturned {
        DeliveryExecutionEvent.validate(metadata, assignment, 11);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

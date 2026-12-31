package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The recipient refused the parcel, or no attempt is left. The driver keeps it until the return.
public record DeliveryReturnRequired(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryReturnRequired";

    public DeliveryReturnRequired {
        DeliveryExecutionEvent.validate(metadata, assignment, 8);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

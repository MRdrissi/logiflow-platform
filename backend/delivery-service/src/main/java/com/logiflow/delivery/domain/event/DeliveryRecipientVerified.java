package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

// The recipient gave the right code. The handover is a separate step, confirmed by the driver.
public record DeliveryRecipientVerified(
        EventMetadata metadata,
        DeliveryAssignment assignment
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryRecipientVerified";

    public DeliveryRecipientVerified {
        DeliveryExecutionEvent.validate(metadata, assignment, 8);
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

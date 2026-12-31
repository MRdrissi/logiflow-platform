package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.util.Objects;

// The sender or the recipient was absent, or the sender did not take the parcel back.
// The delivery stays open and the driver keeps any collected parcel.
public record DeliveryAttemptFailed(
        EventMetadata metadata,
        DeliveryAssignment assignment,
        DeliveryOperation operation,
        // Rank of the attempt for this operation, starting at 1.
        int attempt
) implements DeliveryExecutionEvent {

    public static final String TYPE = "DeliveryAttemptFailed";
    // A return has no maximum: the parcel must be given back.
    public static final int MAX_ATTEMPTS = 2;

    public DeliveryAttemptFailed {
        DeliveryExecutionEvent.validate(metadata, assignment, 5);
        Objects.requireNonNull(operation, "operation");
        if (attempt < 1
                || attempt > MAX_ATTEMPTS && operation != DeliveryOperation.RETURN) {
            throw new IllegalArgumentException("Unexpected attempt number");
        }
    }

    @Override
    public String eventType() {
        return TYPE;
    }
}

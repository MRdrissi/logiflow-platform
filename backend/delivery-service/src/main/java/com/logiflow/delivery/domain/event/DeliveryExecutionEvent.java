package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import java.util.Objects;

// Facts recorded from the departure to the end of the delivery, with the driver and route concerned.
public sealed interface DeliveryExecutionEvent extends DeliveryEvent
        permits DeliveryPickupStarted, DeliveryPickupReached, DeliveryCollected,
        DeliveryDropOffStarted, DeliveryDropOffReached, DeliveryRecipientVerified,
        DeliveryAttemptFailed, DeliveryCompleted, DeliveryInterrupted,
        DeliveryReturnRequired, DeliveryReturnStarted, DeliveryReturnReached, DeliveryReturned,
        DeliveryFailed {

    DeliveryAssignment assignment();

    static void validate(EventMetadata metadata, DeliveryAssignment assignment, int firstVersion) {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(assignment, "assignment");
        if (metadata.aggregateVersion() < firstVersion) {
            throw new IllegalArgumentException("An earlier delivery step is missing");
        }
    }
}

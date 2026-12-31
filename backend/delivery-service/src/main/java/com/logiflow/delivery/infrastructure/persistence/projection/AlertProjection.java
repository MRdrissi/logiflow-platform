package com.logiflow.delivery.infrastructure.persistence.projection;

import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryInterrupted;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.event.DeliveryReturnRequired;
import com.logiflow.delivery.domain.event.DeliveryReturnStarted;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryAlert;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;

import java.util.List;

// The latest alert replaces the previous one.
final class AlertProjection {

    private AlertProjection() {
    }

    // The snapshot includes the new events.
    static DeliveryAlert after(DeliveryAlert current, List<DeliveryEvent> newEvents, Delivery snapshot) {
        DeliveryAlert alert = current;
        for (DeliveryEvent event : newEvents) {
            alert = next(alert, event, snapshot);
        }
        // A return lasts until the end. Only a breakdown or an absence hides it for a while.
        boolean goingBack = snapshot.step() != null
                && snapshot.step().compareTo(ExecutionStep.RETURN_REQUIRED) >= 0;
        return goingBack && (alert == null || alert == DeliveryAlert.DELAYED) ? DeliveryAlert.RETURN : alert;
    }

    private static DeliveryAlert next(DeliveryAlert current, DeliveryEvent event, Delivery snapshot) {
        return switch (event.eventType()) {
            case DeliveryInterrupted.TYPE -> DeliveryAlert.INTERRUPTED;
            case DeliveryAttemptFailed.TYPE -> DeliveryAlert.ABSENCE;
            case DeliveryResumed.TYPE -> snapshot.destination().timeWindow()
                    .minutesLate(((DeliveryResumed) event).estimatedArrivalAt()) > 0
                    ? DeliveryAlert.DELAYED : null;
            case DeliveryPickupStarted.TYPE, DeliveryDropOffStarted.TYPE, DeliveryReturnStarted.TYPE ->
                    current == DeliveryAlert.ABSENCE ? null : current;
            // A breakdown reported meanwhile still holds.
            case DeliveryReturnRequired.TYPE ->
                    current == DeliveryAlert.INTERRUPTED ? current : DeliveryAlert.RETURN;
            case DeliveryReassigned.TYPE, DeliveryCompleted.TYPE, DeliveryFailed.TYPE,
                 DeliveryCancelled.TYPE -> null;
            default -> current;
        };
    }
}

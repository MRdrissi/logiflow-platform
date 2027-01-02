package com.logiflow.tracking.infrastructure.messaging.handler;

import com.logiflow.tracking.domain.model.Tour;
import com.logiflow.tracking.infrastructure.messaging.MessageEnvelope;
import com.logiflow.tracking.infrastructure.messaging.consumer.MessageHandler;
import com.logiflow.tracking.infrastructure.persistence.TourStore;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

// The availability gives the tour: BUSY from the first departure to the last stop.
@Component
@ConditionalOnProperty(name = "logiflow.tracking.enabled", havingValue = "true")
public class DriverEventsHandler implements MessageHandler {

    private final TourStore tours;

    public DriverEventsHandler(TourStore tours) {
        this.tours = tours;
    }

    @Override
    public String queue() {
        return "LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q";
    }

    @Override
    public String subscriber() {
        return "TRACKING_SERVICE";
    }

    @Override
    public void handle(MessageEnvelope event) {
        switch (event.type()) {
            case "DriverCreated", "DriverUpdated", "DriverAvailabilityChanged" -> apply(event);
            // Requests to the delivery service: its answer is a delivery event.
            case "DeliveryAcknowledged", "DeliveryAssignmentProposed", "DeliveryPickupRequested",
                 "DeliveryDropOffRequested", "DeliveryReturnRequested", "DeliveryAttemptsExhausted",
                 "DeliveryReassignmentProposed", "DeliveryTransferConfirmed", "IncidentReported" -> { }
            default -> throw new IllegalArgumentException("Unsupported driver event");
        }
    }

    private void apply(MessageEnvelope event) {
        EventFields.require(event, "Driver");
        UUID driver = event.aggregate().id();
        int version = event.aggregate().version();
        String availability = EventFields.optional(event, "availability");
        if (version <= tours.lockDriver(driver)) {
            return;
        }
        tours.update(driver, version, EventFields.optional(event, "accountId"));

        Instant at = event.occurredAt();
        Tour open = tours.of(driver).stream().filter(tour -> tour.endedAt() == null)
                .findFirst().orElse(null);
        switch (availability == null ? "OFFLINE" : availability) {
            case "BUSY" -> {
                if (open != null && open.interruptedAt() != null) {
                    tours.end(open.id(), at);
                    open = null;
                }
                if (open == null) {
                    tours.start(driver, at);
                }
            }
            case "AVAILABLE" -> {
                if (open != null) {
                    tours.end(open.id(), at);
                }
            }
            // A busy driver cannot end the shift: only a breakdown leads here with an open tour.
            case "OFFLINE" -> {
                if (open != null) {
                    tours.interrupt(open.id(), at);
                }
            }
            default -> throw EventFields.invalid();
        }
    }
}

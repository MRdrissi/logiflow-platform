package com.logiflow.tracking.infrastructure.messaging.handler;

import com.logiflow.tracking.domain.model.DeliveryTracking.Status;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.infrastructure.messaging.MessageEnvelope;
import com.logiflow.tracking.infrastructure.messaging.consumer.MessageHandler;
import com.logiflow.tracking.infrastructure.persistence.DeliveryTrackingStore;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

// Each event is enough to know who is followed, so an earlier one that arrives late changes
// nothing: in particular, nothing opens the tracking again after its end.
@Component
@ConditionalOnProperty(name = "logiflow.tracking.enabled", havingValue = "true")
public class DeliveryEventsHandler implements MessageHandler {

    private final DeliveryTrackingStore deliveries;

    public DeliveryEventsHandler(DeliveryTrackingStore deliveries) {
        this.deliveries = deliveries;
    }

    @Override
    public String queue() {
        return "LOGIFLOW_MESSAGING.DELIVERY_EVENTS_Q";
    }

    @Override
    public String subscriber() {
        return "TRACKING_SERVICE";
    }

    @Override
    public void handle(MessageEnvelope event) {
        EventFields.require(event, "Delivery");
        UUID delivery = event.aggregate().id();
        int version = event.aggregate().version();
        int last = deliveries.lock(delivery);

        // The owner is published only here, so it is read even when it arrives late.
        if ("DeliveryCreated".equals(event.type())) {
            deliveries.setClient(delivery, EventFields.optional(event, "clientId"));
        }
        if (version <= last) {
            return;
        }

        switch (event.type()) {
            case "DeliveryCreated", "DeliveryAssigned", "DeliveryReassigned" ->
                    deliveries.release(delivery, version, Status.WAITING);
            case "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                 "DeliveryDropOffStarted", "DeliveryDropOffReached", "DeliveryRecipientVerified",
                 "DeliveryAttemptFailed", "DeliveryReturnRequired", "DeliveryReturnStarted",
                 "DeliveryReturnReached", "DeliveryReturned", "DeliveryResumed" -> {
                deliveries.activate(delivery, version, EventFields.id(event, "driverId"),
                        event.occurredAt());
                head(delivery, event.type(), event.occurredAt());
            }
            case "DeliveryInterrupted" -> deliveries.interrupt(delivery, version, event.occurredAt());
            case "DeliveryCompleted", "DeliveryFailed", "DeliveryCancelled" ->
                    deliveries.release(delivery, version, Status.ENDED);
            default -> throw new IllegalArgumentException("Unsupported delivery event");
        }
    }

    private void head(UUID delivery, String type, Instant at) {
        switch (type) {
            case "DeliveryPickupStarted" -> deliveries.head(delivery, Stop.Type.PICKUP, at, null);
            case "DeliveryPickupReached" -> deliveries.head(delivery, Stop.Type.PICKUP, null, at);
            case "DeliveryDropOffStarted" -> deliveries.head(delivery, Stop.Type.DROP_OFF, at, null);
            case "DeliveryDropOffReached" -> deliveries.head(delivery, Stop.Type.DROP_OFF, null, at);
            case "DeliveryReturnStarted" -> deliveries.head(delivery, Stop.Type.RETURN, at, null);
            case "DeliveryReturnReached" -> deliveries.head(delivery, Stop.Type.RETURN, null, at);
            // The driver is still at the same stop.
            case "DeliveryRecipientVerified" -> { }
            default -> deliveries.head(delivery, null, null, null);
        }
    }
}

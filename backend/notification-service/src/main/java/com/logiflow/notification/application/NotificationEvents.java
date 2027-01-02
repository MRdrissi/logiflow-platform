package com.logiflow.notification.application;

import com.logiflow.notification.domain.model.DeliveryEvent;
import com.logiflow.notification.domain.model.Notification;
import com.logiflow.notification.domain.model.NotificationType;
import com.logiflow.notification.domain.model.TrackedDelivery;
import com.logiflow.notification.domain.service.DeliveryNotifications;
import com.logiflow.notification.infrastructure.messaging.MessageEnvelope;
import com.logiflow.notification.infrastructure.persistence.DriverAccountStore;
import com.logiflow.notification.infrastructure.persistence.NotificationStore;
import com.logiflow.notification.infrastructure.persistence.TrackedDeliveryStore;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Locale;
import java.util.UUID;

import static com.logiflow.notification.infrastructure.messaging.EventMessages.*;

// Turns each message into notifications, in the transaction of the consumer.
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class NotificationEvents {

    private final TrackedDeliveryStore deliveries;
    private final DriverAccountStore accounts;
    private final NotificationStore notifications;
    private final Clock clock;

    public NotificationEvents(TrackedDeliveryStore deliveries, DriverAccountStore accounts,
                              NotificationStore notifications, Clock clock) {
        this.deliveries = deliveries;
        this.accounts = accounts;
        this.notifications = notifications;
        this.clock = clock;
    }

    // The events of a delivery are applied in version order, whatever the reception order.
    public void deliveryEvent(MessageEnvelope message) {

        DeliveryEvent event = delivery(message);
        TrackedDelivery tracked = deliveries.lock(event.deliveryId());

        if (event.version() <= tracked.version()) return;
        if (event.version() > tracked.version() + 1) {
            deliveries.park(message, event.deliveryId(), event.version());
            return;
        }

        var next = event;
        while (next != null) {
            boolean first = tracked.version() == 0;
            tracked = apply(tracked, next);
            if (first) deliveries.takeParkedDriverMessages(tracked.id()).forEach(this::driverEvent);
            next = deliveries.takeParked(tracked.id(), tracked.version() + 1)
                    .map(parked -> delivery(parked)).orElse(null);
        }
    }

    private TrackedDelivery apply(TrackedDelivery tracked, DeliveryEvent event) {
        DeliveryNotifications.of(tracked, event).forEach(this::save);
        var updated = tracked.after(event);
        deliveries.save(updated, clock.instant());
        return updated;
    }

    public void driverEvent(MessageEnvelope message) {

        switch (message.type()) {
            case "DriverCreated", "DriverUpdated", "DriverAvailabilityChanged" -> {
                require(message, "Driver");
                if (message.payload().hasNonNull("accountId")) {
                    accounts.save(message.aggregate().id(), message.aggregate().version(),
                            text(message.payload(), "accountId"));
                }
            }
            case "IncidentReported" -> {
                require(message, "Incident");
                incident(message);
            }
            case "DeliveryTransferPlanned" -> {
                require(message, "Delivery");
                about(message, NotificationType.ROUTE_UPDATED, id(message.payload(), "driverId"));
            }
            case "DeliveryReplacementNotFound" -> {
                require(message, "Delivery");
                about(message, NotificationType.NO_REPLACEMENT, null);
            }
            // Requests and answers between the two services: the delivery event that follows notifies.
            case "DeliveryAcknowledged", "DeliveryAssignmentProposed", "DeliveryPickupRequested",
                 "DeliveryDropOffRequested", "DeliveryReassignmentProposed", "DeliveryTransferConfirmed",
                 "DeliveryAttemptsExhausted", "DeliveryReturnRequested" -> { }
            // The stops of a route, for the tracking service.
            case "RouteUpdated" -> require(message, "Route");
            default -> throw invalid();
        }
    }

    private void incident(MessageEnvelope message) {

        var body = message.payload();
        var reported = body.path("deliveries");
        // An incident of the whole route concerns several deliveries.
        UUID deliveryId = reported.size() == 1 ? id(reported.get(0), "deliveryId") : null;
        String reason = text(body, "reason").toLowerCase(Locale.ROOT).replace('_', ' ');
        var type = NotificationType.INCIDENT_REPORTED;

        save(new Notification(type + ":" + message.aggregate().id(), type, null, deliveryId,
                type.body(text(body, "reference"), reason)));
    }

    // The queues are independent: the creation of the delivery may not be received yet.
    private void about(MessageEnvelope message, NotificationType type, UUID driverId) {

        UUID deliveryId = message.aggregate().id();
        TrackedDelivery tracked = deliveries.lock(deliveryId);

        if (tracked.version() == 0) {
            deliveries.park(message, deliveryId, null);
            return;
        }

        // The same delivery may need another driver more than once.
        save(new Notification(type + ":" + deliveryId + ":" + message.occurredAt(), type,
                driverId == null ? null : driverId.toString(), deliveryId,
                type.body(tracked.reference())));
    }

    private void save(Notification notification) {
        notifications.save(notification, clock.instant());
    }
}

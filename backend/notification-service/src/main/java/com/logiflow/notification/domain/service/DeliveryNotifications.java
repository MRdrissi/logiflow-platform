package com.logiflow.notification.domain.service;

import com.logiflow.notification.domain.model.DeliveryEvent;
import com.logiflow.notification.domain.model.Notification;
import com.logiflow.notification.domain.model.NotificationType;
import com.logiflow.notification.domain.model.RecipientRole;
import com.logiflow.notification.domain.model.TrackedDelivery;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.logiflow.notification.domain.model.NotificationType.*;

// Who is notified of a delivery event: contract, section 3. An event without any rule, such
// as an arrival or a verified code, is only visible in the tracking.
public final class DeliveryNotifications {

    public static final Duration CLIENT_DELAY = Duration.ofMinutes(5);
    public static final Duration ADMIN_DELAY = Duration.ofMinutes(15);

    private DeliveryNotifications() {
    }

    // The delivery is the one before the event.
    public static List<Notification> of(TrackedDelivery before, DeliveryEvent event) {

        var drafts = new Drafts(before, event);

        switch (event.type()) {
            case "DeliveryAssigned" -> {
                drafts.client(DRIVER_FOUND);
                drafts.driver(NEW_MISSION, event.driverId());
            }
            case "DeliveryReassigned" -> {
                // Before the pickup, the client was not told about any problem.
                if (before.interrupted()) drafts.client(DELIVERY_RESUMED);
                drafts.driver(NEW_MISSION, event.driverId());
                drafts.driver(MISSION_REMOVED, event.previousDriverId());
            }
            case "DeliveryCancelled" -> {
                if (before.driverId() != null) drafts.driver(MISSION_REMOVED, before.driverId());
            }
            case "DeliveryPickupStarted" -> drafts.client(PICKUP_STARTED);
            case "DeliveryCollected" -> drafts.client(PARCEL_COLLECTED);
            case "DeliveryInterrupted" -> drafts.client(DELIVERY_INTERRUPTED);
            case "DeliveryResumed" -> resumed(before, event, drafts);
            case "DeliveryAttemptFailed" -> {
                if ("DROP_OFF".equals(event.operation())) drafts.client(DROP_OFF_FAILED);
            }
            case "DeliveryReturnRequired" -> {
                drafts.client(RETURN_TO_SENDER);
                drafts.admin(RETURN_PLANNED);
            }
            case "DeliveryCompleted" -> drafts.client(DELIVERED);
            case "DeliveryFailed" -> {
                drafts.client(DELIVERY_FAILED);
                drafts.admin(DELIVERY_CLOSED_AS_FAILED);
            }
            default -> { }
        }

        return drafts.notifications;
    }

    private static void resumed(TrackedDelivery before, DeliveryEvent event, Drafts drafts) {

        // A return has no promised time.
        Duration delay = before.returning() ? Duration.ZERO
                : Duration.between(before.dropOffEndAt(), event.estimatedArrivalAt());

        if (delay.compareTo(CLIENT_DELAY) < 0) {
            drafts.client(DELIVERY_RESUMED);
        } else {
            drafts.client(DELAY_EXPECTED, delay.toMinutes());
        }
        if (delay.compareTo(ADMIN_DELAY) >= 0) {
            drafts.admin(MAJOR_DELAY, delay.toMinutes());
        }
    }

    private static final class Drafts {

        private final TrackedDelivery delivery;
        private final DeliveryEvent event;
        private final List<Notification> notifications = new ArrayList<>();

        private Drafts(TrackedDelivery delivery, DeliveryEvent event) {
            this.delivery = delivery;
            this.event = event;
        }

        private void client(NotificationType type, Object... values) {
            if (delivery.clientId() != null) add(type, delivery.clientId(), values);
        }

        private void driver(NotificationType type, UUID driverId) {
            add(type, driverId.toString());
        }

        private void admin(NotificationType type, Object... values) {
            add(type, null, values);
        }

        private void add(NotificationType type, String recipientId, Object... values) {

            var arguments = new ArrayList<Object>();
            arguments.add(delivery.reference());
            arguments.addAll(List.of(values));

            notifications.add(new Notification(
                    type + ":" + event.deliveryId() + ":" + event.version()
                            + (type.recipient() == RecipientRole.DRIVER ? ":" + recipientId : ""),
                    type, recipientId, event.deliveryId(), type.body(arguments.toArray())));
        }
    }
}

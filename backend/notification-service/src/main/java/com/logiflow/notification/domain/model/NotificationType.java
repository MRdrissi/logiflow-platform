package com.logiflow.notification.domain.model;

import static com.logiflow.notification.domain.model.Channel.IN_APP;
import static com.logiflow.notification.domain.model.Channel.PUSH;
import static com.logiflow.notification.domain.model.RecipientRole.ADMIN;
import static com.logiflow.notification.domain.model.RecipientRole.CLIENT;
import static com.logiflow.notification.domain.model.RecipientRole.DRIVER;

// Catalog of the Notification Service contract, section 3. The values are
// a delivery reference, a delay in minutes, or what the comment says. Never a name, an address, a phone number
// or a code.
public enum NotificationType {

    DRIVER_FOUND(CLIENT, PUSH, "Driver found", "A driver will take care of delivery %s."),
    PICKUP_STARTED(CLIENT, PUSH, "Driver on the way", "The driver is on the way to pick up delivery %s."),
    PARCEL_COLLECTED(CLIENT, PUSH, "Parcel collected", "The parcel of delivery %s is with the driver."),
    DELIVERY_INTERRUPTED(CLIENT, PUSH, "Delivery interrupted",
            "Delivery %s is interrupted. We are looking for another driver."),
    DELIVERY_RESUMED(CLIENT, PUSH, "Delivery resumed", "Another driver has taken over delivery %s."),
    DELAY_EXPECTED(CLIENT, PUSH, "Delay expected",
            "Delivery %s has resumed. It should arrive about %d minutes late."),
    DROP_OFF_FAILED(CLIENT, PUSH, "Recipient unavailable",
            "The parcel of delivery %s could not be handed over."),
    RETURN_TO_SENDER(CLIENT, PUSH, "Return to the sender",
            "The parcel of delivery %s is going back to the sender."),
    DELIVERED(CLIENT, PUSH, "Parcel delivered", "Delivery %s is complete."),
    DELIVERY_FAILED(CLIENT, PUSH, "Delivery failed", "Delivery %s could not be completed."),

    NEW_MISSION(DRIVER, PUSH, "New mission", "Delivery %s has been assigned to you."),
    MISSION_REMOVED(DRIVER, PUSH, "Mission removed", "Delivery %s is no longer assigned to you."),
    ROUTE_UPDATED(DRIVER, PUSH, "Route updated",
            "You will receive the parcel of delivery %s from another driver."),

    // Reference and reason of the incident.
    INCIDENT_REPORTED(ADMIN, IN_APP, "Incident reported", "%s was reported: %s."),
    NO_REPLACEMENT(ADMIN, IN_APP, "No replacement driver", "No driver can take over delivery %s yet."),
    MAJOR_DELAY(ADMIN, IN_APP, "Major delay", "Delivery %s should arrive about %d minutes late."),
    RETURN_PLANNED(ADMIN, IN_APP, "Return to the sender",
            "The parcel of delivery %s is going back to the sender."),
    DELIVERY_CLOSED_AS_FAILED(ADMIN, IN_APP, "Delivery failed", "Delivery %s could not be completed."),
    // Channel.
    SENDING_FAILED(ADMIN, IN_APP, "Notifications not sent",
            "Some %s notifications could not be sent. See the sending history.");

    private final RecipientRole recipient;
    private final Channel channel;
    private final String title;
    private final String body;

    NotificationType(RecipientRole recipient, Channel channel, String title, String body) {
        this.recipient = recipient;
        this.channel = channel;
        this.title = title;
        this.body = body;
    }

    public RecipientRole recipient() {
        return recipient;
    }

    public Channel channel() {
        return channel;
    }

    public String title() {
        return title;
    }

    public String body(Object... values) {
        return body.formatted(values);
    }
}

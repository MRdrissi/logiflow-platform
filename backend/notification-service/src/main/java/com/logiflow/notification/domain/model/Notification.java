package com.logiflow.notification.domain.model;

import java.util.UUID;

// The key describes the business fact, not the message: two messages about the same fact
// create one notification.
public record Notification(
        String deduplicationKey,
        NotificationType type,
        String recipientId,
        UUID deliveryId,
        String body
) {

    public Notification {

        if ((type.recipient() == RecipientRole.ADMIN) != (recipientId == null)) {
            throw new IllegalArgumentException("Invalid notification recipient");
        }
    }
}

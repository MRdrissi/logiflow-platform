package com.logiflow.notification.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// One notification and its attempts. The recipient's account is not exposed.
public record SendingHistory(
        UUID id,
        NotificationType type,
        RecipientRole recipientRole,
        Channel channel,
        UUID deliveryId,
        String title,
        String body,
        NotificationStatus status,
        Instant createdAt,
        Instant sentAt,
        Instant nextAttemptAt,
        List<Attempt> attempts
) {

    // The error code is null when the attempt succeeded.
    public record Attempt(int number, Instant attemptedAt, String errorCode) {
    }
}

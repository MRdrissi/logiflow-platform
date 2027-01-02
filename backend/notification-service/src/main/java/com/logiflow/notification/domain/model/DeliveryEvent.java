package com.logiflow.notification.domain.model;

import java.time.Instant;
import java.util.UUID;

// Messaging contract v1, section 3. The fields that an event does not have are null.
public record DeliveryEvent(
        UUID deliveryId,
        int version,
        String type,
        String reference,
        String clientId,
        Instant dropOffEndAt,
        UUID driverId,
        UUID previousDriverId,
        String operation,
        Instant estimatedArrivalAt
) {
}

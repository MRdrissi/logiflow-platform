package com.logiflow.notification.domain.model;

import java.time.Instant;
import java.util.UUID;

// What the notifications need to know about a delivery. Version 0 before DeliveryCreated.
// The client is null when the publisher did not give it.
public record TrackedDelivery(
        UUID id,
        int version,
        String reference,
        String clientId,
        Instant dropOffEndAt,
        UUID driverId,
        boolean interrupted,
        boolean returning
) {

    public static TrackedDelivery unknown(UUID id) {
        return new TrackedDelivery(id, 0, null, null, null, null, false, false);
    }

    // The state after the event.
    public TrackedDelivery after(DeliveryEvent event) {

        boolean created = "DeliveryCreated".equals(event.type());

        return new TrackedDelivery(
                id,
                event.version(),
                created ? event.reference() : reference,
                created ? event.clientId() : clientId,
                created ? event.dropOffEndAt() : dropOffEndAt,
                event.driverId() == null ? driverId : event.driverId(),
                switch (event.type()) {
                    case "DeliveryInterrupted" -> true;
                    case "DeliveryReassigned", "DeliveryResumed" -> false;
                    default -> interrupted;
                },
                returning || "DeliveryReturnRequired".equals(event.type()));
    }
}

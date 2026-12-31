package com.logiflow.driver.domain.model.transfer;

import java.time.Instant;
import java.util.UUID;

// A parcel that has just changed hands. The route of the receiver was computed again.
public record Receipt(
        UUID missionId,
        UUID previousDriverId,
        UUID previousRouteId,
        UUID driverId,
        UUID routeId,
        // At the recipient.
        Instant estimatedArrivalAt
) {
}

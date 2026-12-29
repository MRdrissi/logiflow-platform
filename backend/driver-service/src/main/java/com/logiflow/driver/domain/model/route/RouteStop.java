package com.logiflow.driver.domain.model.route;

import com.logiflow.driver.domain.model.mission.Mission;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RouteStop(
        int rank,
        StopType type,
        UUID deliveryId,
        String deliveryReference,
        Mission.Stop place,
        BigDecimal weightKg,
        BigDecimal volumeM3,
        boolean acknowledged,
        // From the previous stop, or from the depot for the first one.
        BigDecimal distanceKm,
        Instant estimatedArrivalAt,
        Instant completedAt
) {

    public boolean completed() {
        return completedAt != null;
    }
}

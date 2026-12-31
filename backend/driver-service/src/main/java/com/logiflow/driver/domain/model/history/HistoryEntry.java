package com.logiflow.driver.domain.model.history;

import com.logiflow.driver.domain.model.mission.Mission;

import java.time.Instant;
import java.util.UUID;

// One line of the activity of a driver. Only the cities remain: the exact addresses are
// no longer useful. A route has no delivery and no city, a delivery has no stop count.
public record HistoryEntry(
        Type type,
        UUID deliveryId,
        String reference,
        HistoryOutcome outcome,
        Instant endedAt,
        Mission.Route route,
        String pickupCity,
        String destinationCity,
        Integer completedStops
) {

    public enum Type { DELIVERY, ROUTE }
}

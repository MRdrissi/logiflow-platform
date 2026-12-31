package com.logiflow.driver.domain.model.activity;

import java.math.BigDecimal;
import java.time.Instant;

// What a driver is doing now. The activity is null when no route is started.
public record CurrentWork(Activity activity, Load load) {

    // INTERRUPTED: the vehicle broke down and its parcels wait for another driver.
    public enum ActivityStatus { IN_PROGRESS, INTERRUPTED }

    public record Activity(
            ActivityStatus status,
            String routeReference,
            int completedStops,
            int totalStops,
            // Null when the route is interrupted or has no stop left.
            Instant nextArrivalAt
    ) {
    }

    // Parcels on board.
    public record Load(int parcelCount, BigDecimal weightKg, BigDecimal volumeM3) {

        public static final Load EMPTY = new Load(0, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public static final CurrentWork NONE = new CurrentWork(null, Load.EMPTY);
}

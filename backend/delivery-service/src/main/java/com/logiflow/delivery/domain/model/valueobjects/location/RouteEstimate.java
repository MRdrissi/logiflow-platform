package com.logiflow.delivery.domain.model.valueobjects.location;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

// Road trip between two located addresses, in the units and rounding of the contract.
public record RouteEstimate(
        Address pickup,
        Address destination,
        BigDecimal distanceKm,
        int durationMinutes
) {

    public RouteEstimate {
        Objects.requireNonNull(pickup, "pickup");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(distanceKm, "distanceKm");

        if (!pickup.hasCoordinates() || !destination.hasCoordinates()) {
            throw new IllegalArgumentException("Coordinates are required");
        }

        if (distanceKm.signum() < 0 || durationMinutes < 0) {
            throw new IllegalArgumentException("Distance and duration must be nonnegative");
        }

        distanceKm = distanceKm.setScale(1, RoundingMode.HALF_UP);
    }

    public static RouteEstimate of(
            Address pickup, Address destination,
            BigDecimal distanceMeters, BigDecimal durationSeconds
    ) {
        return new RouteEstimate(
                pickup,
                destination,
                distanceMeters.movePointLeft(3),
                durationSeconds.divide(BigDecimal.valueOf(60), 0, RoundingMode.CEILING)
                        .intValueExact()
        );
    }
}

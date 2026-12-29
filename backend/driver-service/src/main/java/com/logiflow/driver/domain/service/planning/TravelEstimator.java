package com.logiflow.driver.domain.service.planning;

import java.math.BigDecimal;
import java.util.Collection;

// Must always answer: a routing failure cannot undo an assignment already decided.
public interface TravelEstimator {

    // Without trailing zeros, so the same place read from JSON and Oracle is equal.
    record Position(BigDecimal latitude, BigDecimal longitude) {

        private static final double DETOUR_FACTOR = 1.3;
        private static final double KM_PER_HOUR = 30;

        public Position {
            latitude = latitude.stripTrailingZeros();
            longitude = longitude.stripTrailingZeros();
        }

        // Approximation from the great-circle distance, used without road data.
        public Leg approximateLegTo(Position other) {
            double from = Math.toRadians(latitude.doubleValue());
            double to = Math.toRadians(other.latitude.doubleValue());
            double lon = Math.toRadians(other.longitude.subtract(longitude).doubleValue());
            double h = Math.pow(Math.sin((to - from) / 2), 2)
                    + Math.cos(from) * Math.cos(to) * Math.pow(Math.sin(lon / 2), 2);
            double kilometers = 12742 * Math.asin(Math.sqrt(Math.min(1, h))) * DETOUR_FACTOR;
            return new Leg(kilometers, (long) Math.ceil(kilometers * 3600 / KM_PER_HOUR));
        }
    }

    record Leg(double kilometers, long seconds) {}

    interface Travel {
        Leg between(Position from, Position to);
    }

    Travel estimate(Collection<Position> positions);
}

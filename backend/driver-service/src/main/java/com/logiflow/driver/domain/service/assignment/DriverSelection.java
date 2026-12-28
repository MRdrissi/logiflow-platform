package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.Driver;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DriverSelection {
    record Position(BigDecimal latitude, BigDecimal longitude) {

        // Great-circle distance.
        public double kilometersTo(Position other) {
            double from = Math.toRadians(latitude.doubleValue());
            double to = Math.toRadians(other.latitude.doubleValue());
            double lon = Math.toRadians(other.longitude.subtract(longitude).doubleValue());
            double h = Math.pow(Math.sin((to - from) / 2), 2)
                    + Math.cos(from) * Math.cos(to) * Math.pow(Math.sin(lon / 2), 2);
            return 12742 * Math.asin(Math.sqrt(Math.min(1, h)));
        }
    }
    record Reservation(Instant start, Instant end, Position pickup, Position destination) {}
    record Candidate(Driver driver, List<Reservation> reservations) {
        public Candidate {
            reservations = List.copyOf(reservations);
        }
    }

    Optional<UUID> select(DeliveryJob job, List<Candidate> candidates, Instant now);
}

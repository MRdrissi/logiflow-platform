package com.logiflow.tracking.domain.model.eta;

import com.logiflow.tracking.domain.model.Position;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// What is known of an open tour. The signal is null after a breakdown: nothing more is expected.
public record TourProgress(
        UUID driverId, Instant startedAt, Instant interruptedAt,
        Position position, Signal signal, List<Arrival> stops
) {
    // Without an estimated arrival, the driver is there or nothing reliable is known.
    public record Arrival(
            UUID deliveryId, Stop.Type type, Instant reachedAt,
            Instant estimatedArrivalAt, boolean early, int delayMinutes
    ) {
        public static Arrival unknown(Stop stop) {
            return new Arrival(stop.deliveryId(), stop.type(), stop.reachedAt(), null, false, 0);
        }
    }

    public enum Signal {
        LIVE,
        // The last position is shown with its time.
        OLD,
        // Too old to announce an arrival.
        LOST;

        private static final Duration OLD_AFTER = Duration.ofMinutes(1);
        private static final Duration LOST_AFTER = Duration.ofMinutes(3);

        public static Signal of(Position position, Instant now) {
            if (position == null) {
                return LOST;
            }
            Duration silence = Duration.between(position.measuredAt(), now);
            return silence.compareTo(LOST_AFTER) > 0 ? LOST
                    : silence.compareTo(OLD_AFTER) > 0 ? OLD : LIVE;
        }
    }
}

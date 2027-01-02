package com.logiflow.tracking.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

// From the first departure of the driver to the last stop.
public record Tour(UUID id, Instant startedAt, Instant interruptedAt, Instant endedAt) {

    // Also the time left to send late positions.
    public static final Duration RETENTION = Duration.ofHours(24);

    // A breakdown freezes the position, even while the driver waits to hand a parcel over.
    public boolean covers(Instant measuredAt) {
        Instant last = interruptedAt != null ? interruptedAt : endedAt;
        return !measuredAt.isBefore(startedAt) && (last == null || !measuredAt.isAfter(last));
    }

    public boolean expired(Instant now) {
        return endedAt != null && endedAt.plus(RETENTION).isBefore(now);
    }
}

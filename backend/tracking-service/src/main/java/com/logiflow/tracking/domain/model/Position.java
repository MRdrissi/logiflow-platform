package com.logiflow.tracking.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

// A place measured by the phone of the driver. The measurement time identifies it in a tour:
// a position sent again has the same one.
public record Position(Instant measuredAt, BigDecimal latitude, BigDecimal longitude) {

    public Position {
        if (measuredAt == null || latitude == null || longitude == null) {
            throw new IllegalArgumentException(
                    "A position requires measuredAt, latitude and longitude");
        }
        measuredAt = measuredAt.truncatedTo(ChronoUnit.MILLIS);
        latitude = latitude.setScale(6, RoundingMode.HALF_UP);
        longitude = longitude.setScale(6, RoundingMode.HALF_UP);
    }

    // A phone without a fix may send exactly 0, 0, in the middle of the ocean.
    public boolean possible() {
        return latitude.abs().compareTo(BigDecimal.valueOf(90)) <= 0
                && longitude.abs().compareTo(BigDecimal.valueOf(180)) <= 0
                && (latitude.signum() != 0 || longitude.signum() != 0);
    }
}

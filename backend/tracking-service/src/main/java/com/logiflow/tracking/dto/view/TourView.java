package com.logiflow.tracking.dto.view;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.Tour;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// The positions are in measurement order, whatever the order of reception.
public record TourView(
        UUID driverId,
        Instant startedAt,
        Instant interruptedAt,
        Instant endedAt,
        List<Position> positions
) {

    public static TourView of(UUID driverId, Tour tour, List<Position> positions) {
        return new TourView(driverId, tour.startedAt(), tour.interruptedAt(), tour.endedAt(), positions);
    }
}

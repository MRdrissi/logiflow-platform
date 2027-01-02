package com.logiflow.tracking.domain.service;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Stop;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// The prediction of EPIC-07 can replace the implementation without any other change.
public interface TravelForecast {

    // One duration per stop: from the last position to the first stop, then between the stops.
    List<Duration> legs(Trip trip, Instant now);

    void forgetAllExcept(Set<UUID> tourIds);

    // The latest positions, the last one being the current one, and the remaining stops in order.
    record Trip(UUID tourId, List<Position> track, List<Stop> stops) {
        public Position position() {
            return track.get(track.size() - 1);
        }
    }
}

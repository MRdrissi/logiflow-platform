package com.logiflow.tracking.domain.service;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// Same input, same arrivals. The rules are those of the route planned by the driver service.
public final class ArrivalPlanner {

    private static final Duration SERVICE = Duration.ofMinutes(5);

    private ArrivalPlanner() {
    }

    public static List<Arrival> plan(List<Stop> stops, List<Duration> legs, Position position, Instant now) {
        List<Arrival> arrivals = new ArrayList<>();
        Instant clock = position.measuredAt();

        for (int i = 0; i < stops.size(); i++) {
            Stop stop = stops.get(i);
            if (stop.reachedAt() != null) {
                arrivals.add(Arrival.unknown(stop));
                clock = later(now, later(stop.reachedAt(), stop.startAt()).plus(SERVICE));
                continue;
            }
            Instant arrival = later(now, clock.plus(legs.get(i)));
            // An early driver waits for the opening of the window.
            Instant announced = later(arrival, stop.startAt());
            boolean early = Duration.between(arrival, stop.startAt()).toMinutes() > 0;
            long delay = stop.canBeLate() ? Duration.between(stop.endAt(), arrival).toMinutes() : 0;
            arrivals.add(new Arrival(stop.deliveryId(), stop.type(), null, announced, early,
                    (int) Math.max(0, delay)));
            clock = announced.plus(SERVICE);
        }
        return arrivals;
    }

    private static Instant later(Instant a, Instant b) {
        return a.isBefore(b) ? b : a;
    }
}

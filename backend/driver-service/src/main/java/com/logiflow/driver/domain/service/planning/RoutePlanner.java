package com.logiflow.driver.domain.service.planning;

import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Leg;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Travel;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// Tries every place for a pickup and its drop-off. The other stops keep their order
// and nothing is inserted before a completed stop or a stop the driver has left for.
public final class RoutePlanner {

    private static final long SERVICE_SECONDS = 300;

    // Among equal plans, the first one found wins, so the result is repeatable.
    private static final Comparator<Plan> BEST = Comparator.comparing(Plan::overloaded)
            .thenComparingLong(Plan::lateSeconds)
            .thenComparingLong(Plan::travelSeconds)
            .thenComparing(Plan::finishAt);

    // A new attempt waits: the other stops come first rather than an idle driver.
    private static final Comparator<Plan> SOONEST = Comparator.comparing(Plan::overloaded)
            .thenComparingLong(Plan::lateSeconds)
            .thenComparing(Plan::finishAt)
            .thenComparingLong(Plan::travelSeconds);

    private RoutePlanner() {
    }

    public record Visit(PlannedStop stop, double kilometers, Instant arrivalAt) {}

    // The stops contain the whole route, the visits only what remains to be done.
    public record Plan(
            List<PlannedStop> stops, List<Visit> visits,
            boolean overloaded, long lateSeconds, long travelSeconds, Instant finishAt
    ) {}

    public static Plan schedule(Position depot, List<PlannedStop> stops, Travel travel, Instant now) {
        Position from = depot;
        Instant clock = now;
        BigDecimal weight = BigDecimal.ZERO;
        BigDecimal volume = BigDecimal.ZERO;
        boolean overloaded = false;
        long late = 0;
        long driving = 0;
        List<Visit> visits = new ArrayList<>();

        for (var stop : stops) {
            boolean pickup = stop.type() == StopType.PICKUP;
            weight = pickup ? weight.add(stop.weightKg()) : weight.subtract(stop.weightKg());
            volume = pickup ? volume.add(stop.volumeM3()) : volume.subtract(stop.volumeM3());

            if (stop.completedAt() != null) {
                clock = later(clock, stop.completedAt());
            } else {
                overloaded |= weight.compareTo(Vehicle.MAX_WEIGHT_KG) > 0
                        || volume.compareTo(Vehicle.MAX_VOLUME_M3) > 0;
                Leg leg = travel.between(from, stop.position());
                Instant arrival = clock.plusSeconds(leg.seconds());
                if (stop.departedAt() != null) {
                    arrival = later(stop.departedAt().plusSeconds(leg.seconds()), clock);
                }
                // The driver arrives when the window opens, never before.
                arrival = later(arrival, stop.startAt());
                clock = arrival.plusSeconds(SERVICE_SECONDS);
                driving += leg.seconds();
                late += Math.max(0, Duration.between(stop.endAt(), clock).toSeconds());
                visits.add(new Visit(stop, leg.kilometers(), arrival));
            }
            from = stop.position();
        }
        return new Plan(List.copyOf(stops), visits, overloaded, late, driving, clock);
    }

    public static Plan insert(
            Position depot, List<PlannedStop> stops, List<PlannedStop> added, Travel travel, Instant now
    ) {
        return insert(depot, stops, added, travel, now, BEST);
    }

    // The stops to do again: the pickup with its drop-off, the drop-off alone or the return.
    public static Plan reschedule(
            Position depot, List<PlannedStop> stops, List<PlannedStop> retried, Travel travel, Instant now
    ) {
        return insert(depot, stops, retried, travel, now, SOONEST);
    }

    private static Plan insert(
            Position depot, List<PlannedStop> stops, List<PlannedStop> added, Travel travel, Instant now,
            Comparator<Plan> order
    ) {
        int first = 0;
        for (int i = 0; i < stops.size(); i++) {
            if (stops.get(i).completedAt() != null || stops.get(i).departedAt() != null) first = i + 1;
        }
        Plan best = null;
        for (int pickup = first; pickup <= stops.size(); pickup++) {
            for (int dropOff = pickup; dropOff <= stops.size(); dropOff++) {
                var places = new ArrayList<>(stops);
                if (added.size() > 1) places.add(dropOff, added.get(1));
                places.add(pickup, added.get(0));
                Plan plan = schedule(depot, places, travel, now);
                if (best == null || order.compare(plan, best) < 0) best = plan;
            }
        }
        return best;
    }

    private static Instant later(Instant a, Instant b) {
        return a.isBefore(b) ? b : a;
    }
}

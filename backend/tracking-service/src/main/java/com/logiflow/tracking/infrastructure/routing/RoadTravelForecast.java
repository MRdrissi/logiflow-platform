package com.logiflow.tracking.infrastructure.routing;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Place;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.service.TravelForecast;
import com.logiflow.tracking.infrastructure.routing.Itinerary.Leg;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Follows the driver on the itinerary in memory. The provider is asked in the background: until
// it answers, or without it, the distance is approximated.
@Component
class RoadTravelForecast implements TravelForecast {

    private static final Logger LOG = LoggerFactory.getLogger(RoadTravelForecast.class);
    private static final Duration REFRESH = Duration.ofMinutes(5);
    private static final Duration MIN_INTERVAL = Duration.ofMinutes(1);
    private static final double OFF_ROUTE_METERS = 100;
    private static final int OFF_ROUTE_POSITIONS = 3;
    private static final int THREADS = 4;

    private final OpenRouteServiceDirections directions;
    private final Executor executor;
    private final Map<UUID, Known> tours = new ConcurrentHashMap<>();

    @Autowired
    RoadTravelForecast(OpenRouteServiceDirections directions) {
        this(directions, Executors.newFixedThreadPool(THREADS));
    }

    RoadTravelForecast(OpenRouteServiceDirections directions, Executor executor) {
        this.directions = directions;
        this.executor = executor;
    }

    private static final class Known {
        private volatile Itinerary itinerary;
        private volatile Instant requestedAt;
        private volatile boolean waiting;
    }

    @PreDestroy
    void stop() {
        if (executor instanceof ExecutorService service) {
            service.shutdownNow();
        }
    }

    @Override
    public void forgetAllExcept(Set<UUID> tourIds) {
        tours.keySet().retainAll(tourIds);
    }

    @Override
    public List<Duration> legs(Trip trip, Instant now) {
        if (trip.stops().isEmpty()) {
            return List.of();
        }
        Known known = tours.computeIfAbsent(trip.tourId(), key -> new Known());
        if (requestNeeded(known, trip, now)) {
            request(known, trip, now);
        }
        Itinerary itinerary = known.itinerary;
        List<Duration> legs = new ArrayList<>();
        Place from = Place.of(trip.position());
        for (Stop stop : trip.stops()) {
            double seconds = legs.isEmpty() ? first(itinerary, from, stop) : next(itinerary, from, stop.place());
            legs.add(Duration.ofSeconds(Math.round(seconds)));
            from = stop.place();
        }
        return legs;
    }

    private static double first(Itinerary itinerary, Place position, Stop stop) {
        if (stop.reachedAt() != null) {
            return 0;
        }
        Leg leg = itinerary == null ? null : itinerary.to(stop.place()).orElse(null);
        if (leg == null) {
            return position.approximateSecondsTo(stop.place());
        }
        var progress = leg.progress(position);
        // Far from the line, the shortest way is no longer the remaining part of it.
        return progress.metersAway() > OFF_ROUTE_METERS
                ? position.approximateSecondsTo(stop.place()) : progress.remainingSeconds();
    }

    private static double next(Itinerary itinerary, Place from, Place to) {
        return itinerary == null ? from.approximateSecondsTo(to)
                : itinerary.between(from, to).map(Leg::seconds).orElseGet(() -> from.approximateSecondsTo(to));
    }

    private boolean requestNeeded(Known known, Trip trip, Instant now) {
        Stop target = trip.stops().get(0);
        if (!directions.configured() || known.waiting || target.reachedAt() != null
                || known.requestedAt != null && known.requestedAt.plus(MIN_INTERVAL).isAfter(now)) {
            return false;
        }
        Itinerary itinerary = known.itinerary;
        return itinerary == null
                || !itinerary.requestedAt().plus(REFRESH).isAfter(now)
                || target.departedAt() != null && target.departedAt().isAfter(itinerary.requestedAt())
                || itinerary.to(target.place()).map(leg -> offRoute(leg, itinerary, trip)).orElse(true);
    }

    private static boolean offRoute(Leg leg, Itinerary itinerary, Trip trip) {
        List<Position> since = trip.track().stream()
                .filter(position -> position.measuredAt().isAfter(itinerary.requestedAt())).toList();
        return since.size() >= OFF_ROUTE_POSITIONS
                && since.subList(since.size() - OFF_ROUTE_POSITIONS, since.size()).stream()
                .allMatch(position -> leg.progress(Place.of(position)).metersAway() > OFF_ROUTE_METERS);
    }

    private void request(Known known, Trip trip, Instant now) {
        known.requestedAt = now;
        known.waiting = true;
        List<Place> places = new ArrayList<>(List.of(Place.of(trip.position())));
        trip.stops().stream().limit(OpenRouteServiceDirections.MAX_PLACES - 1)
                .forEach(stop -> places.add(stop.place()));
        executor.execute(() -> {
            try {
                known.itinerary = new Itinerary(now, directions.legs(places));
            } catch (RuntimeException exception) {
                // The previous itinerary stays in use. The message may quote coordinates.
                LOG.warn("No itinerary from the routing service: {}", exception.getClass().getSimpleName());
            } finally {
                known.waiting = false;
            }
        });
    }
}

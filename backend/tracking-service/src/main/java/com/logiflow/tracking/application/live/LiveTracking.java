package com.logiflow.tracking.application.live;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.Tour;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;
import com.logiflow.tracking.domain.model.eta.TourProgress.Signal;
import com.logiflow.tracking.domain.service.ArrivalPlanner;
import com.logiflow.tracking.domain.service.TravelForecast;
import com.logiflow.tracking.domain.service.TravelForecast.Trip;
import com.logiflow.tracking.infrastructure.persistence.TourStore;
import com.logiflow.tracking.infrastructure.persistence.route.RouteStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// Forecasts every open tour again. The result stays in memory: it is never older than one run.
@Service
public class LiveTracking {

    private static final Logger LOG = LoggerFactory.getLogger(LiveTracking.class);
    // Enough to notice a driver who leaves the itinerary.
    private static final int TRACK_LENGTH = 3;

    private final TourStore tours;
    private final RouteStore routes;
    private final TravelForecast forecast;
    private final DelayAlerts alerts;
    private final Clock clock;
    private volatile Map<UUID, TourProgress> progress = Map.of();

    public LiveTracking(
            TourStore tours, RouteStore routes, TravelForecast forecast, DelayAlerts alerts, Clock clock
    ) {
        this.tours = tours;
        this.routes = routes;
        this.forecast = forecast;
        this.alerts = alerts;
        this.clock = clock;
    }

    public Collection<TourProgress> all() {
        return progress.values();
    }

    public Optional<TourProgress> of(UUID driverId) {
        return Optional.ofNullable(progress.get(driverId));
    }

    public void refresh() {
        Map<UUID, TourProgress> next = new LinkedHashMap<>();
        Set<UUID> open = new HashSet<>();
        tours.open().forEach((driver, tour) -> {
            open.add(tour.id());
            try {
                next.put(driver, follow(driver, tour, clock.instant()));
            } catch (RuntimeException exception) {
                // One tour never stops the others. The message may quote a position.
                LOG.warn("Tour not forecast: {}", exception.getClass().getSimpleName());
            }
        });
        forecast.forgetAllExcept(open);
        progress = next;
    }

    private TourProgress follow(UUID driver, Tour tour, Instant now) {
        List<Position> track = tours.latestPositions(tour.id(), TRACK_LENGTH);
        List<Stop> stops = routes.remaining(driver);
        Position position = track.isEmpty() ? null : track.get(track.size() - 1);
        Signal signal = tour.interruptedAt() != null ? null : Signal.of(position, now);
        if (signal == null || signal == Signal.LOST) {
            return new TourProgress(driver, tour.startedAt(), tour.interruptedAt(), position, signal,
                    stops.stream().map(Arrival::unknown).toList());
        }
        List<Arrival> arrivals = ArrivalPlanner.plan(
                stops, forecast.legs(new Trip(tour.id(), track, stops), now), position, now);
        alerts.check(driver, tour.id(), stops, arrivals, now);
        return new TourProgress(driver, tour.startedAt(), null, position, signal, arrivals);
    }
}

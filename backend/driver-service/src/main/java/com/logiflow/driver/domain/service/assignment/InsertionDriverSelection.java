package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.service.planning.PlannedStop;
import com.logiflow.driver.domain.service.planning.RoutePlanner;
import com.logiflow.driver.domain.service.planning.TravelEstimator;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Travel;

import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

// Chooses the driver whose route grows the least when the delivery is inserted.
public class InsertionDriverSelection implements DriverSelection {

    private record Choice(UUID id, long addedSeconds, int load) {}

    private final TravelEstimator travelEstimator;

    public InsertionDriverSelection(TravelEstimator travelEstimator) {
        this.travelEstimator = travelEstimator;
    }

    @Override
    public Optional<UUID> select(DeliveryJob job, List<Candidate> candidates, Instant now) {
        var eligible = candidates.stream().filter(c -> eligible(job, c)).toList();
        if (eligible.isEmpty()) {
            return Optional.empty();
        }
        var travel = travelEstimator.estimate(positions(job, eligible));
        return eligible.stream()
                .flatMap(c -> evaluate(job, c, travel, now).stream())
                .min(Comparator.comparingLong(Choice::addedSeconds)
                        .thenComparingInt(Choice::load)
                        .thenComparing(c -> c.id().toString()))
                .map(Choice::id);
    }

    private static boolean eligible(DeliveryJob job, Candidate c) {
        Driver driver = c.driver();
        Instant start = job.pickup().timeWindow().startAt();
        Instant end = job.destination().timeWindow().endAt();
        return "MA".equalsIgnoreCase(job.pickup().address().countryCode())
                && driver.accountStatus() == AccountStatus.ACTIVE
                && (driver.availability() == Availability.AVAILABLE || driver.availability() == Availability.BUSY)
                && fold(driver.depot().city()).equals(fold(job.pickup().address().city()))
                && c.otherDays().stream().noneMatch(s -> s.start().isBefore(end) && s.end().isAfter(start));
    }

    private static Optional<Choice> evaluate(DeliveryJob job, Candidate c, Travel travel, Instant now) {
        var depot = depot(c);
        var route = RoutePlanner.schedule(depot, c.stops(), travel, now);
        for (var reserved : c.reserved()) {
            route = RoutePlanner.insert(depot, route.stops(), reserved.stops("reserved"), travel, now);
        }
        var plan = RoutePlanner.insert(depot, route.stops(), job.stops("new"), travel, now);
        // A route already late stays usable if the new delivery adds no delay.
        if (plan.overloaded() || plan.lateSeconds() > route.lateSeconds()) {
            return Optional.empty();
        }
        return Optional.of(new Choice(c.driver().id(),
                plan.travelSeconds() - route.travelSeconds(), route.stops().size()));
    }

    private static LinkedHashSet<Position> positions(DeliveryJob job, List<Candidate> candidates) {
        var stops = new ArrayList<>(job.stops("new"));
        var positions = new LinkedHashSet<Position>();
        for (var c : candidates) {
            positions.add(depot(c));
            stops.addAll(c.stops());
            c.reserved().forEach(r -> stops.addAll(r.stops("reserved")));
        }
        stops.stream().map(PlannedStop::position).forEach(positions::add);
        return positions;
    }

    private static Position depot(Candidate c) {
        return new Position(c.driver().depot().latitude(), c.driver().depot().longitude());
    }

    private static String fold(String city) {
        return Normalizer.normalize(city.strip(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }
}

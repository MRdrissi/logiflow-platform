package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.mission.Mission.Stop;

import java.text.Normalizer;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

// Conservative until route insertion: never assume capacity is free between two stops.
public class WindowDriverSelection implements DriverSelection {

    private static final long SERVICE_SECONDS = 300;
    private static final double KM_PER_HOUR = 30;
    private record Choice(UUID id, Instant finish, int count) {}

    @Override
    public Optional<UUID> select(DeliveryJob job, List<Candidate> candidates, Instant now) {
        if (job.parcel().weightKg().compareTo(Vehicle.MAX_WEIGHT_KG) > 0
                || job.parcel().volumeM3().compareTo(Vehicle.MAX_VOLUME_M3) > 0
                || !"MA".equalsIgnoreCase(job.pickup().address().countryCode())) {
            return Optional.empty();
        }
        return candidates.stream()
                .flatMap(c -> evaluate(job, c, now).stream())
                .min(Comparator.comparing(Choice::finish)
                        .thenComparingInt(Choice::count)
                        .thenComparing(c -> c.id().toString()))
                .map(Choice::id);
    }

    private Optional<Choice> evaluate(DeliveryJob job, Candidate c, Instant now) {
        var driver = c.driver();
        var depot = driver.depot();
        if (driver.accountStatus() != AccountStatus.ACTIVE
                || (driver.availability() != Availability.AVAILABLE && driver.availability() != Availability.BUSY)
                || !fold(depot.city()).equals(fold(job.pickup().address().city()))) {
            return Optional.empty();
        }

        var from = new Position(depot.latitude(), depot.longitude());
        Instant departure = now;
        Reservation next = null;
        Reservation previous = null;
        for (var block : c.reservations()) {
            if (!block.end().isAfter(job.pickup().timeWindow().startAt())) {
                if (previous == null || block.end().isAfter(previous.end())) {
                    previous = block;
                }
            } else if (!block.start().isBefore(job.destination().timeWindow().endAt())) {
                if (next == null || block.start().isBefore(next.start())) {
                    next = block;
                }
            } else {
                return Optional.empty();
            }
        }
        if (previous != null) {
            departure = later(departure, previous.end());
            from = previous.destination();
        }
        Instant picked = finish(departure, from, job.pickup());
        Instant delivered = finish(picked, position(job.pickup()), job.destination());
        if (picked.isAfter(job.pickup().timeWindow().endAt())
                || delivered.isAfter(job.destination().timeWindow().endAt())
                || (next != null && delivered.plusSeconds(travelSeconds(
                        position(job.destination()), next.pickup())).isAfter(next.start()))) {
            return Optional.empty();
        }
        return Optional.of(new Choice(driver.id(), delivered, c.reservations().size()));
    }

    private static Instant finish(Instant departure, Position from, Stop stop) {
        Instant arrival = departure.plusSeconds(travelSeconds(from, position(stop)));
        return later(arrival, stop.timeWindow().startAt()).plusSeconds(SERVICE_SECONDS);
    }

    private static Instant later(Instant a, Instant b) {
        return a.isBefore(b) ? b : a;
    }

    private static Position position(Stop stop) {
        return new Position(stop.address().latitude(), stop.address().longitude());
    }

    private static long travelSeconds(Position a, Position b) {
        return (long) Math.ceil(a.kilometersTo(b) * 3600 / KM_PER_HOUR);
    }

    private static String fold(String city) {
        return Normalizer.normalize(city.strip(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }
}

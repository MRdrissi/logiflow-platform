package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.mission.Mission.Address;
import com.logiflow.driver.domain.model.mission.Mission.Stop;
import com.logiflow.driver.domain.model.mission.Mission.TimeWindow;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.planning.PlannedStop;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

// The last field is the stop at the sender when the parcel goes back, null otherwise.
public record DeliveryJob(String reference, Stop pickup, Stop destination, Load parcel, Stop returnTo) {

    public static final ZoneId ROUTE_ZONE = ZoneId.of("Africa/Casablanca");

    public DeliveryJob(String reference, Stop pickup, Stop destination, Load parcel) {
        this(reference, pickup, destination, parcel, null);
    }

    public DeliveryJob {
        checkText(reference, 100);
        checkStop(pickup);
        checkStop(destination);
        if (returnTo != null) checkStop(returnTo);
        if (parcel == null || pickup.timeWindow().startAt().isAfter(destination.timeWindow().endAt())) {
            throw new IllegalArgumentException("Invalid delivery job");
        }
    }

    public LocalDate routeDate() {
        return pickup.timeWindow().startAt().atZone(ROUTE_ZONE).toLocalDate();
    }

    // The parcel is taken from another driver, now, instead of its sender.
    public DeliveryJob from(Address meetingPoint, Instant now) {
        var window = destination.timeWindow();
        return new DeliveryJob(reference,
                new Stop(meetingPoint, new TimeWindow(now, later(window.endAt(), now))),
                new Stop(destination.address(), new TimeWindow(window.startAt(), later(window.endAt(), now))),
                parcel, returnTo == null ? null : new Stop(returnTo.address(), new TimeWindow(
                        returnTo.timeWindow().startAt(), later(returnTo.timeWindow().endAt(), endOfDay(now)))));
    }

    // The parcel can no longer be handed over: it goes back to its sender.
    public DeliveryJob returned(Instant now) {
        return new DeliveryJob(reference, pickup, destination, parcel,
                new Stop(pickup.address(), new TimeWindow(now, endOfDay(now))));
    }

    public static Instant endOfDay(Instant at) {
        return at.atZone(ROUTE_ZONE).toLocalDate().plusDays(1).atStartOfDay(ROUTE_ZONE).toInstant();
    }

    // Accepts a late arrival, counted from now when a window is already closed.
    public DeliveryJob lateBy(Duration delay, Instant now) {
        return new DeliveryJob(reference, lateBy(pickup, delay, now), lateBy(destination, delay, now), parcel,
                returnTo == null ? null : lateBy(returnTo, delay, now));
    }

    private static Stop lateBy(Stop stop, Duration delay, Instant now) {
        var window = stop.timeWindow();
        return new Stop(stop.address(),
                new TimeWindow(window.startAt(), later(window.endAt(), now).plus(delay)));
    }

    private static Instant later(Instant a, Instant b) {
        return a.isBefore(b) ? b : a;
    }

    // The pickup, then the place where the parcel leaves the vehicle.
    public List<PlannedStop> stops(String mission) {
        return List.of(stop(mission, StopType.PICKUP, pickup), returnTo == null
                ? stop(mission, StopType.DROP_OFF, destination) : stop(mission, StopType.RETURN, returnTo));
    }

    private PlannedStop stop(String mission, StopType type, Stop stop) {
        return new PlannedStop(mission, type,
                new Position(stop.address().latitude(), stop.address().longitude()),
                stop.timeWindow().startAt(), stop.timeWindow().endAt(),
                parcel.weightKg(), parcel.volumeM3(), null, null);
    }

    public record Load(String category, BigDecimal weightKg, Boolean fragile, BigDecimal volumeM3) {
        public Load {
            checkText(category, 20);
            if (weightKg == null || weightKg.signum() <= 0 || weightKg.stripTrailingZeros().scale() > 3
                    || volumeM3 == null || volumeM3.signum() <= 0 || fragile == null) {
                throw new IllegalArgumentException("Invalid parcel");
            }
        }
    }

    private static void checkStop(Stop stop) {
        if (stop == null || stop.address() == null || stop.timeWindow() == null
                || stop.timeWindow().startAt() == null || stop.timeWindow().endAt() == null
                || stop.timeWindow().startAt().isAfter(stop.timeWindow().endAt())) {
            throw new IllegalArgumentException("Invalid stop");
        }
        Address a = stop.address();
        checkText(a.street(), 255);
        checkText(a.city(), 100);
        if (a.countryCode() == null || a.countryCode().length() != 2
                || (a.postalCode() != null && a.postalCode().length() > 20)
                || a.latitude() == null || a.latitude().abs().compareTo(BigDecimal.valueOf(90)) > 0
                || a.longitude() == null || a.longitude().abs().compareTo(BigDecimal.valueOf(180)) > 0) {
            throw new IllegalArgumentException("Invalid stop address");
        }
    }

    private static void checkText(String text, int limit) {
        if (text == null || text.isBlank() || text.length() > limit) {
            throw new IllegalArgumentException("Missing or invalid delivery field");
        }
    }
}

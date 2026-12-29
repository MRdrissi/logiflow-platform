package com.logiflow.driver.dto.route;

import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.dto.DriverView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

// Route body of the Driver Service contract, section 3.
public record RouteView(
        String reference,
        LocalDate date,
        int version,
        int completedStops,
        int totalStops,
        BigDecimal remainingDistanceKm,
        DriverView.LoadView load,
        List<StopView> stops
) {

    // At most one stop is NEXT.
    public enum StopStatus { COMPLETED, NEXT, PENDING }

    public record StopView(
            int rank,
            StopType type,
            StopStatus status,
            UUID deliveryId,
            String deliveryReference,
            boolean acknowledged,
            Mission.Address address,
            Mission.TimeWindow timeWindow,
            Instant estimatedArrivalAt,
            Instant completedAt
    ) {
    }

    public static RouteView from(Route route) {

        RouteStop next = route.nextStop().orElse(null);
        List<RouteStop> onBoard = route.parcelsOnBoard();

        return new RouteView(
                route.reference(),
                route.date(),
                route.version(),
                route.completedStops(),
                route.stops().size(),
                route.remainingDistanceKm(),
                new DriverView.LoadView(onBoard.size(),
                        sum(onBoard, RouteStop::weightKg),
                        sum(onBoard, RouteStop::volumeM3)),
                route.stops().stream().map(stop -> view(stop, next)).toList());
    }

    private static StopView view(RouteStop stop, RouteStop next) {

        StopStatus status = stop.completed() ? StopStatus.COMPLETED
                : stop.equals(next) ? StopStatus.NEXT : StopStatus.PENDING;

        return new StopView(stop.rank(), stop.type(), status,
                stop.deliveryId(), stop.deliveryReference(), stop.acknowledged(),
                stop.place().address(), stop.place().timeWindow(),
                stop.estimatedArrivalAt(), stop.completedAt());
    }

    private static BigDecimal sum(
            List<RouteStop> stops, Function<RouteStop, BigDecimal> quantity
    ) {
        return stops.stream().map(quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}

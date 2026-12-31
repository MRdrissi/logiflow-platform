package com.logiflow.driver.domain.model.route;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// The stops are ordered by rank.
public record Route(String reference, LocalDate date, int version, List<RouteStop> stops) {

    // The only stop the driver may execute: no stop is ever skipped.
    public Optional<RouteStop> nextStop() {
        return stops.stream().filter(stop -> !stop.completed()).findFirst();
    }

    public boolean nextIsPickupOf(UUID deliveryId) {
        return nextIs(StopType.PICKUP, deliveryId);
    }

    // The pickup of a parcel always comes before its drop-off: the parcel is on board.
    public boolean nextIsDropOffOf(UUID deliveryId) {
        return nextIs(StopType.DROP_OFF, deliveryId);
    }

    // It exists only for a parcel on board.
    public boolean nextIsReturnOf(UUID deliveryId) {
        return nextIs(StopType.RETURN, deliveryId);
    }

    // Same rule as for a mission: after the day of the route, only the deliveries still open
    // keep their exact addresses.
    public Route asSeenOn(LocalDate today) {
        if (!today.isAfter(date)) {
            return this;
        }
        Set<UUID> open = Stream.concat(
                        stops.stream().filter(stop -> !stop.completed()), parcelsOnBoard().stream())
                .map(RouteStop::deliveryId)
                .collect(Collectors.toSet());

        return new Route(reference, date, version, stops.stream()
                .map(stop -> open.contains(stop.deliveryId()) ? stop : stop.cityOnly())
                .toList());
    }

    private boolean nextIs(StopType type, UUID deliveryId) {
        return nextStop().filter(stop -> stop.type() == type
                && stop.deliveryId().equals(deliveryId)).isPresent();
    }

    public int completedStops() {
        return (int) stops.stream().filter(RouteStop::completed).count();
    }

    // Changes only when a stop is completed: there is no live position before EPIC-05.
    public BigDecimal remainingDistanceKm() {
        return stops.stream().filter(stop -> !stop.completed())
                .map(RouteStop::distanceKm).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // Pickups already made, without a drop-off or a return yet: one per parcel on board.
    public List<RouteStop> parcelsOnBoard() {

        Set<UUID> unloaded = stops.stream()
                .filter(stop -> stop.completed() && stop.type() != StopType.PICKUP)
                .map(RouteStop::deliveryId)
                .collect(Collectors.toSet());

        return stops.stream()
                .filter(stop -> stop.completed() && stop.type() == StopType.PICKUP)
                .filter(stop -> !unloaded.contains(stop.deliveryId()))
                .toList();
    }
}

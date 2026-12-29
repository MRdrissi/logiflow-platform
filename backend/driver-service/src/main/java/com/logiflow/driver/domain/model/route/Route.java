package com.logiflow.driver.domain.model.route;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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

    // Pickups already made and not dropped off yet: one per parcel on board.
    public List<RouteStop> parcelsOnBoard() {

        Set<UUID> droppedOff = stops.stream()
                .filter(stop -> stop.completed() && stop.type() == StopType.DROP_OFF)
                .map(RouteStop::deliveryId)
                .collect(Collectors.toSet());

        return stops.stream()
                .filter(stop -> stop.completed() && stop.type() == StopType.PICKUP)
                .filter(stop -> !droppedOff.contains(stop.deliveryId()))
                .toList();
    }
}

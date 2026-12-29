package com.logiflow.driver.domain.repository.route;

import com.logiflow.driver.domain.model.route.Route;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface RouteStore {

    // Earliest unfinished route. A route of a past day counts only if it was started,
    // because parcels may still be on board.
    Optional<Route> findCurrent(UUID driverId, LocalDate today);

    Optional<Route> find(UUID driverId, String reference);

    // The identifier carried by the assignment events of the delivery.
    Optional<Route> findById(UUID routeId);
}

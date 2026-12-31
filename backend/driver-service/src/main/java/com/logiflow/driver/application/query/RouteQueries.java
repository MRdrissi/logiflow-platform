package com.logiflow.driver.application.query;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.route.RouteNotFoundException;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.route.RouteStore;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

@Service
public class RouteQueries {

    private final DriverStore drivers;
    private final RouteStore routes;
    private final Clock clock;

    public RouteQueries(DriverStore drivers, RouteStore routes, Clock clock) {
        this.drivers = drivers;
        this.routes = routes;
        this.clock = clock;
    }

    public Route current(String accountId) {
        return routes.findCurrent(driverId(accountId), today())
                .map(route -> route.asSeenOn(today()))
                .orElseThrow(RouteNotFoundException::new);
    }

    public Route detail(String accountId, String reference) {
        return routes.find(driverId(accountId), reference)
                .map(route -> route.asSeenOn(today()))
                .orElseThrow(RouteNotFoundException::new);
    }

    // For an administrator, whichever driver owns the route.
    public Route detail(UUID routeId) {
        return routes.findById(routeId).orElseThrow(RouteNotFoundException::new);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(MissionQueries.LOCAL_ZONE));
    }

    private UUID driverId(String accountId) {
        return drivers.findByAccount(accountId)
                .orElseThrow(DriverNotFoundException::new).id();
    }
}

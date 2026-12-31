package com.logiflow.driver.application.command.incident;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.incident.IdempotencyConflictException;
import com.logiflow.driver.domain.exception.mission.MissionCompletedException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.route.RouteNotFoundException;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.incident.IncidentStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.service.IncidentEvents;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// The system decides the consequences of a report: a driver can neither close a delivery
// nor leave it with this command.
@Service
public class ReportIncidentHandler {

    private final DriverStore drivers;
    private final MissionStore missions;
    private final RouteStore routes;
    private final IncidentStore incidents;
    private final IncidentEvents events;
    private final DriverActivityHandler activity;
    private final TransactionOperations transactions;
    private final Clock clock;

    public ReportIncidentHandler(
            DriverStore drivers, MissionStore missions, RouteStore routes,
            IncidentStore incidents, IncidentEvents events, DriverActivityHandler activity,
            TransactionOperations transactions, Clock clock
    ) {
        this.drivers = drivers;
        this.missions = missions;
        this.routes = routes;
        this.incidents = incidents;
        this.events = events;
        this.activity = activity;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Incident handle(String accountId, ReportIncident command) {
        return transactions.execute(status -> {

            UUID driverId = drivers.findByAccount(accountId)
                    .orElseThrow(DriverNotFoundException::new).id();

            // Same lock as the changes of the route: the operations stay true below.
            drivers.lock(driverId).orElseThrow(DriverNotFoundException::new);

            // A repeated report publishes nothing, even once the mission is over.
            var existing = incidents.find(command.incidentId());
            if (existing.isPresent()) {
                if (!existing.get().reportedBy().driverId().equals(driverId)
                        || !command.matches(existing.get())) {
                    throw new IdempotencyConflictException();
                }
                return existing.get();
            }

            Instant now = clock.instant();
            Route route = command.scope() == IncidentScope.ROUTE
                    ? currentRoute(driverId, now)
                    : routeOf(driverId, command, now);
            Set<UUID> deliveries = command.scope() == IncidentScope.ROUTE
                    ? deliveries(route.stops().stream().filter(stop -> !stop.completed()).toList())
                    : Set.of(command.deliveryId());

            Incident incident = incidents.insert(command, driverId, route.reference(),
                    deliveries, deliveries(route.parcelsOnBoard()), now);
            events.reported(incident);

            // The delivery service interrupts the deliveries in progress, then the system
            // looks for other drivers. This driver keeps the parcels on board.
            if (command.reason() == IncidentReason.VEHICLE_BREAKDOWN) {
                activity.becameUnavailable(driverId);
            }

            return incident;
        });
    }

    private Route currentRoute(UUID driverId, Instant now) {
        return routes.findCurrent(driverId, LocalDate.ofInstant(now, MissionQueries.LOCAL_ZONE))
                .orElseThrow(RouteNotFoundException::new);
    }

    private Route routeOf(UUID driverId, ReportIncident command, Instant now) {

        UUID deliveryId = command.deliveryId();
        Mission mission = missions.find(driverId, deliveryId)
                .orElseThrow(MissionNotFoundException::new);

        if (mission.removed()) {
            throw new MissionRemovedException();
        }
        if (mission.completedAt() != null) {
            throw new MissionCompletedException();
        }

        Route route = routes.find(driverId, mission.route().reference())
                .orElseThrow(RouteNotFoundException::new);

        boolean onBoard = deliveries(route.parcelsOnBoard()).contains(deliveryId);
        boolean returning = mission.returnRequiredAt() != null;
        switch (command.reason()) {
            // Once the parcel is collected, the sender is expected only for its return.
            case SENDER_UNAVAILABLE -> Mission.requireWaited(returning ? mission.returnReachedAt()
                    : onBoard ? null : mission.pickupReachedAt(), now);
            case RECIPIENT_UNAVAILABLE ->
                    Mission.requireWaited(returning ? null : mission.dropOffReachedAt(), now);
            // By the recipient, or by the sender for a return. There is nothing to wait for.
            case PARCEL_REFUSED -> Mission.requireArrived(
                    returning ? mission.returnReachedAt() : mission.dropOffReachedAt());
            default -> { }
        }

        return route;
    }

    private static Set<UUID> deliveries(List<RouteStop> stops) {
        return stops.stream().map(RouteStop::deliveryId).collect(Collectors.toSet());
    }
}

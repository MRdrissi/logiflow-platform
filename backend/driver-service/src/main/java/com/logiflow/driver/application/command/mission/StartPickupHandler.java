package com.logiflow.driver.application.command.mission;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.route.RouteNotStartedException;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.domain.service.MissionEvents;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

// Asks for the departure. The delivery service decides, because the client may cancel meanwhile.
@Service
public class StartPickupHandler {

    private final DriverStore drivers;
    private final MissionStore missions;
    private final RouteStore routes;
    private final TransferStore transfers;
    private final DriverActivityHandler activity;
    private final MissionEvents events;
    private final TransactionOperations transactions;
    private final Clock clock;

    public StartPickupHandler(
            DriverStore drivers, MissionStore missions, RouteStore routes,
            TransferStore transfers, DriverActivityHandler activity, MissionEvents events,
            TransactionOperations transactions, Clock clock
    ) {
        this.drivers = drivers;
        this.missions = missions;
        this.routes = routes;
        this.transfers = transfers;
        this.activity = activity;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Mission handle(String accountId, UUID deliveryId) {
        return transactions.execute(status -> {

            UUID driverId = drivers.findByAccount(accountId)
                    .orElseThrow(DriverNotFoundException::new).id();

            // Shifts, assignments and removals take the same lock: nothing changes below.
            drivers.lock(driverId).orElseThrow(DriverNotFoundException::new);

            Mission mission = find(driverId, deliveryId);
            mission.requireReadyForDeparture();

            // A repeated command publishes nothing.
            if (mission.pickupRequestedAt() != null) {
                return mission.asSeenOn(LocalDate.now(clock.withZone(MissionQueries.LOCAL_ZONE)));
            }

            Instant now = clock.instant();
            LocalDate today = LocalDate.ofInstant(now, MissionQueries.LOCAL_ZONE);

            Route route = routes.findCurrent(driverId, today)
                    .filter(current -> current.nextIsPickupOf(deliveryId))
                    .orElseThrow(StopNotNextException::new);

            // Without a route today, the current one is the next: leaving the day before
            // would end the client's right to cancel too early.
            if (route.date().isAfter(today)) {
                throw new RouteNotStartedException();
            }

            mission.requireAttemptOpen(now);

            // The driver must know the new stops before going on.
            if (transfers.awaitsAcknowledgement(driverId)) {
                throw new RouteUpdateNotAcknowledgedException();
            }

            // Refused when the driver is not on shift.
            activity.routeStarted(driverId);

            MissionStore.Departure departure =
                    missions.requestPickup(driverId, deliveryId, now);
            events.pickupRequested(
                    departure.missionId(), deliveryId, driverId, departure.routeId(), now);

            return find(driverId, deliveryId);
        });
    }

    private Mission find(UUID driverId, UUID deliveryId) {
        return missions.find(driverId, deliveryId)
                .orElseThrow(MissionNotFoundException::new);
    }
}

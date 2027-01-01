package com.logiflow.driver.application.command.mission;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.domain.exception.delivery.DeliveryInterruptedException;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.transfer.Transfer;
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

// Asks for the departure to the sender, with a parcel that could not be handed over. As for
// the drop-off, the rank is checked here and the delivery service records the step.
@Service
public class StartReturnHandler {

    private final DriverStore drivers;
    private final MissionStore missions;
    private final RouteStore routes;
    private final TransferStore transfers;
    private final DriverActivityHandler activity;
    private final MissionEvents events;
    private final TransactionOperations transactions;
    private final Clock clock;

    public StartReturnHandler(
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

            // Same lock as the assignments and the completed stops: the rank stays true below.
            drivers.lock(driverId).orElseThrow(DriverNotFoundException::new);

            Mission mission = find(driverId, deliveryId);
            mission.requireReadyForDeparture();

            // A repeated command publishes nothing.
            if (mission.returnRequestedAt() != null) {
                return mission.asSeenOn(LocalDate.now(clock.withZone(MissionQueries.LOCAL_ZONE)));
            }

            // After a transfer, the delivery service must first record the new driver.
            if (transfers.find(driverId, deliveryId)
                    .filter(Transfer::awaitsResumption)
                    .isPresent()) {
                throw new DeliveryInterruptedException();
            }

            Instant now = clock.instant();
            routes.findCurrent(driverId, LocalDate.ofInstant(now, MissionQueries.LOCAL_ZONE))
                    .filter(route -> route.nextIsReturnOf(deliveryId))
                    .orElseThrow(StopNotNextException::new);

            mission.requireAttemptOpen(now);

            // The driver must know the new stops before going on.
            if (transfers.awaitsAcknowledgement(driverId)) {
                throw new RouteUpdateNotAcknowledgedException();
            }

            // Refused when the driver is not on shift.
            activity.routeStarted(driverId);

            MissionStore.Departure departure =
                    missions.requestReturn(driverId, deliveryId, now);
            events.returnRequested(
                    departure.missionId(), deliveryId, driverId, departure.routeId(), now);

            return find(driverId, deliveryId);
        });
    }

    private Mission find(UUID driverId, UUID deliveryId) {
        return missions.find(driverId, deliveryId)
                .orElseThrow(MissionNotFoundException::new);
    }
}

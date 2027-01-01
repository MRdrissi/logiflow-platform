package com.logiflow.driver.application.command.mission;

import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.service.MissionEvents;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

// Allowed even when the driver is offline: a mission often arrives the day before.
@Service
public class AcknowledgeMissionHandler {

    private final DriverStore drivers;
    private final MissionStore missions;
    private final MissionEvents events;
    private final TransactionOperations transactions;
    private final Clock clock;

    public AcknowledgeMissionHandler(
            DriverStore drivers, MissionStore missions, MissionEvents events,
            TransactionOperations transactions, Clock clock
    ) {
        this.drivers = drivers;
        this.missions = missions;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Mission handle(String accountId, UUID deliveryId) {
        return transactions.execute(status -> {

            UUID driverId = drivers.findByAccount(accountId)
                    .orElseThrow(DriverNotFoundException::new).id();
            Instant now = clock.instant();

            // Empty for a repeated command, which publishes nothing.
            missions.acknowledge(driverId, deliveryId, now).ifPresent(missionId ->
                    events.acknowledged(missionId, deliveryId, driverId, now));

            // A transfer changes the route, not the delivery: no message.
            missions.acknowledgeTransfer(driverId, deliveryId, now);

            Mission mission = missions.find(driverId, deliveryId)
                    .orElseThrow(MissionNotFoundException::new);

            if (mission.removed()) {
                throw new MissionRemovedException();
            }

            return mission.asSeenOn(LocalDate.ofInstant(now, MissionQueries.LOCAL_ZONE));
        });
    }
}

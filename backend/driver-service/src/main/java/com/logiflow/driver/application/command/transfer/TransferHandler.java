package com.logiflow.driver.application.command.transfer;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.application.query.MissionQueries;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.exception.transfer.HandoverNotConfirmedException;
import com.logiflow.driver.domain.exception.transfer.TransferNotFoundException;
import com.logiflow.driver.domain.exception.transfer.TransferWithoutReceiverException;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.domain.service.MissionEvents;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

// The two confirmations of a transfer. The accounts of the drivers are the proof: there is
// no code. A repeated confirmation changes nothing.
@Service
public class TransferHandler {

    private final DriverStore drivers;
    private final TransferStore transfers;
    private final RouteStore routes;
    private final DriverActivityHandler activity;
    private final MissionEvents events;
    private final TransactionOperations transactions;
    private final Clock clock;

    public TransferHandler(
            DriverStore drivers, TransferStore transfers, RouteStore routes,
            DriverActivityHandler activity, MissionEvents events,
            TransactionOperations transactions, Clock clock
    ) {
        this.drivers = drivers;
        this.transfers = transfers;
        this.routes = routes;
        this.activity = activity;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    // The sender broke down and is off shift: only the identity counts.
    public Transfer confirmHandover(String accountId, UUID deliveryId) {
        return transactions.execute(status -> {

            UUID driverId = driver(accountId);
            transfers.lock(deliveryId);
            Transfer transfer = find(driverId, deliveryId, Transfer.Role.SENDER);

            if (transfer.handedOverAt() != null) {
                return transfer;
            }
            if (transfer.to() == null) {
                throw new TransferWithoutReceiverException();
            }

            transfers.confirmHandover(deliveryId, clock.instant());

            return find(driverId, deliveryId, Transfer.Role.SENDER);
        });
    }

    // The parcel changes hands here, once both drivers have confirmed. The delivery service
    // then resumes the delivery with this driver.
    public Transfer confirmReceipt(String accountId, UUID deliveryId) {
        return transactions.execute(status -> {

            UUID driverId = driver(accountId);
            transfers.lock(deliveryId);
            Transfer transfer = find(driverId, deliveryId, Transfer.Role.RECEIVER);

            if (transfer.receivedAt() != null) {
                return transfer;
            }
            if (transfer.handedOverAt() == null) {
                throw new HandoverNotConfirmedException();
            }

            // The meeting is a stop of the route: no stop before it is skipped.
            Instant now = clock.instant();
            routes.findCurrent(driverId, LocalDate.ofInstant(now, MissionQueries.LOCAL_ZONE))
                    .filter(route -> route.nextIsPickupOf(deliveryId))
                    .orElseThrow(StopNotNextException::new);

            // The driver must know the new stops before going on.
            if (transfers.awaitsAcknowledgement(driverId)) {
                throw new RouteUpdateNotAcknowledgedException();
            }

            // Refused when the driver is not on shift.
            activity.routeStarted(driverId);
            Receipt receipt = transfers.confirmReceipt(deliveryId, now);
            events.transferConfirmed(deliveryId, receipt, now);

            return find(driverId, deliveryId, Transfer.Role.RECEIVER);
        });
    }

    private UUID driver(String accountId) {
        return drivers.findByAccount(accountId)
                .orElseThrow(DriverNotFoundException::new).id();
    }

    private Transfer find(UUID driverId, UUID deliveryId, Transfer.Role role) {
        return transfers.find(driverId, deliveryId)
                .filter(transfer -> transfer.role() == role)
                .orElseThrow(TransferNotFoundException::new);
    }
}

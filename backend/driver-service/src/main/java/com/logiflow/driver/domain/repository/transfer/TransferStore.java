package com.logiflow.driver.domain.repository.transfer;

import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.model.transfer.Transfer;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferStore {

    // Transfers that this driver has to give or to receive, oldest first.
    List<Transfer> findPending(UUID driverId);

    // Reserves the delivery, then both drivers, until the end of the current transaction.
    void lock(UUID deliveryId);

    // The latest transfer of this delivery for this driver, even completed.
    Optional<Transfer> find(UUID driverId, UUID deliveryId);

    // A parcel to receive was added to the route, and the driver has not acknowledged it.
    boolean awaitsAcknowledgement(UUID driverId);

    // The caller holds the lock and has checked the state of the transfer.
    void confirmHandover(UUID deliveryId, Instant at);

    // Moves the parcel from one load to the other. Same conditions.
    Receipt confirmReceipt(UUID deliveryId, Instant at);
}

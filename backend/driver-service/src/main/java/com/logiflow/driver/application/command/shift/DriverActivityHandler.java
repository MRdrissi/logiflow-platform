package com.logiflow.driver.application.command.shift;

import com.logiflow.driver.domain.model.Driver;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.util.UUID;

// Availability changes decided by the system. They have no HTTP route: the code of
// routes and incidents calls them, and they join its transaction.
@Service
public class DriverActivityHandler {

    private final AvailabilityChange availability;
    private final TransactionOperations transactions;

    DriverActivityHandler(AvailabilityChange availability, TransactionOperations transactions) {
        this.availability = availability;
        this.transactions = transactions;
    }

    public Driver routeStarted(UUID driverId) {
        return transactions.execute(
                status -> availability.apply(driverId, Driver::startRoute));
    }

    public Driver routeEnded(UUID driverId) {
        return transactions.execute(
                status -> availability.apply(driverId, Driver::endRoute));
    }

    // For example after a breakdown that immobilizes the vehicle.
    public Driver becameUnavailable(UUID driverId) {
        return transactions.execute(
                status -> availability.apply(driverId, Driver::becomeUnavailable));
    }
}

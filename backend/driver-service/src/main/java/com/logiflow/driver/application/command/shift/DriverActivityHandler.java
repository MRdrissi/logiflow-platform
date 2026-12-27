package com.logiflow.driver.application.command.shift;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.util.UUID;
import java.util.function.UnaryOperator;

// Availability changes decided by the system. They have no HTTP route: the code of
// routes and incidents calls them, and they join its transaction.
@Service
public class DriverActivityHandler {

    private final DriverStore drivers;
    private final TransactionOperations transactions;
    private final Clock clock;

    public DriverActivityHandler(
            DriverStore drivers, TransactionOperations transactions, Clock clock
    ) {
        this.drivers = drivers;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Driver routeStarted(UUID driverId) {
        return change(driverId, driver -> driver.startRoute(clock.instant()));
    }

    public Driver routeEnded(UUID driverId) {
        return change(driverId, driver -> driver.endRoute(clock.instant()));
    }

    // For example after a breakdown that immobilizes the vehicle.
    public Driver becameUnavailable(UUID driverId) {
        return change(driverId, driver -> driver.becomeUnavailable(clock.instant()));
    }

    private Driver change(UUID driverId, UnaryOperator<Driver> operation) {
        return transactions.execute(status -> {

            Driver current = drivers.lock(driverId)
                    .orElseThrow(DriverNotFoundException::new);
            Driver changed = operation.apply(current);

            if (!changed.equals(current)) {
                drivers.update(changed);
            }

            return changed;
        });
    }
}

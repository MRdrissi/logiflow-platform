package com.logiflow.driver.application.command.shift;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Instant;
import java.util.UUID;
import java.util.function.BiFunction;

// Only the driver starts or ends a shift. Closing the application changes nothing.
@Service
public class ShiftHandler {

    private final DriverStore drivers;
    private final AvailabilityChange availability;
    private final TransactionOperations transactions;

    ShiftHandler(
            DriverStore drivers, AvailabilityChange availability,
            TransactionOperations transactions
    ) {
        this.drivers = drivers;
        this.availability = availability;
        this.transactions = transactions;
    }

    public Driver start(String accountId) {
        return change(accountId, Driver::startShift);
    }

    public Driver end(String accountId) {
        return change(accountId, Driver::endShift);
    }

    private Driver change(String accountId, BiFunction<Driver, Instant, Driver> operation) {
        return transactions.execute(status -> {

            // Like the profile, this can be the first access of the driver.
            drivers.activate(accountId);

            UUID id = drivers.findByAccount(accountId)
                    .orElseThrow(DriverNotFoundException::new).id();

            return availability.apply(id, operation);
        });
    }
}

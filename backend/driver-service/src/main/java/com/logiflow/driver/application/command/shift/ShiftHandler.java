package com.logiflow.driver.application.command.shift;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.util.UUID;
import java.util.function.UnaryOperator;

// Only the driver starts or ends a shift. Closing the application changes nothing.
@Service
public class ShiftHandler {

    private final DriverStore drivers;
    private final TransactionOperations transactions;
    private final Clock clock;

    public ShiftHandler(DriverStore drivers, TransactionOperations transactions, Clock clock) {
        this.drivers = drivers;
        this.transactions = transactions;
        this.clock = clock;
    }

    public Driver start(String accountId) {
        return change(accountId, driver -> driver.startShift(clock.instant()));
    }

    public Driver end(String accountId) {
        return change(accountId, driver -> driver.endShift(clock.instant()));
    }

    private Driver change(String accountId, UnaryOperator<Driver> operation) {
        return transactions.execute(status -> {

            // Like the profile, this can be the first access of the driver.
            drivers.activate(accountId);

            UUID id = drivers.findByAccount(accountId)
                    .orElseThrow(DriverNotFoundException::new).id();

            // The state is read again under the lock.
            Driver current = drivers.lock(id).orElseThrow(DriverNotFoundException::new);
            Driver changed = operation.apply(current);

            if (!changed.equals(current)) {
                drivers.update(changed);
            }

            return changed;
        });
    }
}

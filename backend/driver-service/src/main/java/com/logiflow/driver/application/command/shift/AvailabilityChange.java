package com.logiflow.driver.application.command.shift;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverEvents;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BiFunction;

// Saves and publishes one availability change. Must be called in a transaction.
@Component
class AvailabilityChange {

    private final DriverStore drivers;
    private final DriverEvents events;
    private final Clock clock;

    AvailabilityChange(DriverStore drivers, DriverEvents events, Clock clock) {
        this.drivers = drivers;
        this.events = events;
        this.clock = clock;
    }

    // The state is read under the lock, so the first change wins.
    Driver apply(UUID driverId, BiFunction<Driver, Instant, Driver> operation) {

        Driver current = drivers.lock(driverId)
                .orElseThrow(DriverNotFoundException::new);

        Instant now = clock.instant();
        Driver changed = operation.apply(current, now);

        // A repeated command saves and publishes nothing.
        if (!changed.equals(current)) {
            drivers.update(changed);
            events.availabilityChanged(changed, now);
        }

        return changed;
    }
}

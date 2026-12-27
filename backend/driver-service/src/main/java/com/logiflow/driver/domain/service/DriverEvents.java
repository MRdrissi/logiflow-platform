package com.logiflow.driver.domain.service;

import com.logiflow.driver.domain.model.Driver;

import java.time.Instant;

// Must be called in the transaction that saves the driver.
public interface DriverEvents {

    void created(Driver driver, Instant occurredAt);

    void updated(Driver driver, Instant occurredAt);

    void availabilityChanged(Driver driver, Instant occurredAt);
}

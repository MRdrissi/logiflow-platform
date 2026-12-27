package com.logiflow.driver.domain.command;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;

import java.util.UUID;

public record UpdateDriver(
        UUID driverId,
        int expectedVersion,
        Driver.Identity identity,
        String depotCode,
        Vehicle vehicle
) {
}

package com.logiflow.driver.domain.command;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;

public record CreateDriver(
        Driver.Identity identity,
        String depotCode,
        Vehicle vehicle
) {
}

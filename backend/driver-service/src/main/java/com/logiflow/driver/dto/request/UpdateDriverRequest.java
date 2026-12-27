package com.logiflow.driver.dto.request;

import com.logiflow.driver.domain.command.CreateDriver;
import com.logiflow.driver.domain.command.UpdateDriver;

import java.util.UUID;

// The fields of a creation, with the version displayed in the form.
public record UpdateDriverRequest(
        Integer expectedVersion,
        String firstName,
        String lastName,
        String email,
        String phoneNumber,
        String depotCode,
        DriverRequest.VehicleRequest vehicle
) {

    public UpdateDriver toCommand(UUID driverId) {

        if (expectedVersion == null || expectedVersion < 1) {
            throw new IllegalArgumentException("Invalid expected version");
        }

        CreateDriver fields = new DriverRequest(
                firstName, lastName, email, phoneNumber, depotCode, vehicle).toCommand();

        return new UpdateDriver(driverId, expectedVersion,
                fields.identity(), fields.depotCode(), fields.vehicle());
    }
}

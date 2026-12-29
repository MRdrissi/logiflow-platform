package com.logiflow.driver.dto.request;

import com.logiflow.driver.domain.command.CreateDriver;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.VehicleType;

// Missing fields stay null here: the domain objects validate them.
public record DriverRequest(
        String firstName,
        String lastName,
        String email,
        String phoneNumber,
        String depotCode,
        VehicleRequest vehicle
) {

    public record VehicleRequest(
            String type, String brand, String model, String registrationNumber
    ) {
        private Vehicle toDomain() {
            return new Vehicle(
                    VehicleType.CAR.name().equals(type) ? VehicleType.CAR : null,
                    brand, model, registrationNumber);
        }
    }

    public CreateDriver toCommand() {

        if (vehicle == null) {
            throw new IllegalArgumentException("A vehicle is required");
        }

        return new CreateDriver(
                new Driver.Identity(firstName, lastName, email, phoneNumber),
                depotCode,
                vehicle.toDomain());
    }
}

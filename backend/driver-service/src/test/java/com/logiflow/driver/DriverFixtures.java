package com.logiflow.driver;

import com.logiflow.driver.domain.command.CreateDriver;
import com.logiflow.driver.domain.command.UpdateDriver;
import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// Data of the contract examples.
public final class DriverFixtures {

    public static final Instant NOW = Instant.parse("2027-01-10T12:00:00Z");

    public static final UUID DRIVER_ID =
            UUID.fromString("5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21");

    public static final Depot RABAT = new Depot("RABAT", "Rabat depot", "Rabat",
            new BigDecimal("34.0209"), new BigDecimal("-6.8416"));

    public static final Driver.Identity IDENTITY = new Driver.Identity(
            "Youssef", "Test", "youssef.test@example.com", "+212600000003");

    public static final Vehicle VEHICLE =
            new Vehicle(VehicleType.CAR, "Renault", "Kangoo", "41235-A-1");

    public static final CreateDriver COMMAND =
            new CreateDriver(IDENTITY, "RABAT", VEHICLE);

    public static final String REQUEST = """
            {
              "firstName": "Youssef",
              "lastName": "Test",
              "email": "youssef.test@example.com",
              "phoneNumber": "+212600000003",
              "depotCode": "RABAT",
              "vehicle": {
                "type": "CAR",
                "brand": "Renault",
                "model": "Kangoo",
                "registrationNumber": "41235-A-1"
              }
            }
            """;

    public static UpdateDriver update(Driver.Identity identity) {
        return new UpdateDriver(DRIVER_ID, 1, identity, "RABAT", VEHICLE);
    }

    public static Driver.Identity identity(String email, String phoneNumber) {
        return new Driver.Identity("Youssef", "Test", email, phoneNumber);
    }

    private DriverFixtures() {
    }

    public static Driver driver(AccountStatus status) {
        return new Driver(DRIVER_ID, IDENTITY, RABAT, VEHICLE,
                status, Availability.OFFLINE, null, 1, NOW, NOW);
    }

    public static Driver onShift(AccountStatus status, Availability availability) {
        return new Driver(DRIVER_ID, IDENTITY, RABAT, VEHICLE,
                status, availability, NOW, 1, NOW, NOW);
    }
}

package com.logiflow.driver.domain.model;

import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DriverTest {

    @Test
    void normalizesUniqueFields() {

        var identity = new Driver.Identity(
                " Youssef ", "El-Fassi", "Youssef.Test@Example.com", "+212600000003");
        var vehicle = new Vehicle(VehicleType.CAR, "Renault", "Kangoo", " 41235-a-1 ");

        assertEquals("Youssef", identity.firstName());
        assertEquals("youssef.test@example.com", identity.email());
        assertEquals("41235-A-1", vehicle.registrationNumber());
    }

    @ParameterizedTest
    @CsvSource({
            "'', Test, a@example.com, +212600000003",
            "Youssef, <b>, a@example.com, +212600000003",
            "Youssef, Test, not-an-email, +212600000003",
            "Youssef, Test, a@example, +212600000003",
            "Youssef, Test, a@example.com, 0600000003",
            "Youssef, Test, a@example.com, +2126"
    })
    void refusesInvalidIdentity(String first, String last, String email, String phone) {
        assertThrows(IllegalArgumentException.class,
                () -> new Driver.Identity(first, last, email, phone));
    }

    @Test
    void refusesEveryChangeDuringARoute() {

        Driver active = driver(AccountStatus.ACTIVE);
        Driver busy = new Driver(active.id(), active.identity(), active.depot(),
                active.vehicle(), active.accountStatus(), Availability.BUSY,
                active.version(), active.createdAt(), active.updatedAt());

        assertThrows(DriverBusyException.class, () -> busy.update(
                identity(IDENTITY.email(), "+212600000004"), RABAT, VEHICLE, NOW));
    }

    @ParameterizedTest
    @CsvSource({"PENDING, PENDING", "SENT, PENDING", "ACTIVE, ACTIVE", "SUSPENDED, SUSPENDED"})
    void needsANewInvitationWhenTheEmailChangesBeforeTheFirstAccess(
            AccountStatus before, AccountStatus after
    ) {
        Driver updated = driver(before).update(
                identity("new@example.com", IDENTITY.phoneNumber()),
                RABAT, VEHICLE, NOW.plusSeconds(60));

        assertEquals(after, updated.accountStatus());
        assertEquals(2, updated.version());
        assertEquals(NOW, updated.createdAt());
        assertEquals(NOW.plusSeconds(60), updated.updatedAt());
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "123456789012345678901"})
    void refusesInvalidRegistrationNumber(String registrationNumber) {
        assertThrows(IllegalArgumentException.class, () ->
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", registrationNumber));
    }
}

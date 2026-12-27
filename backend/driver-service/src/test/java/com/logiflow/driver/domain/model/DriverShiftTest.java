package com.logiflow.driver.domain.model;

import com.logiflow.driver.domain.exception.shift.AccountSuspendedException;
import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class DriverShiftTest {

    private static final Instant LATER = NOW.plusSeconds(3600);

    @Test
    void startsAndEndsAShift() {

        Driver started = driver(AccountStatus.ACTIVE).startShift(NOW);

        assertEquals(Availability.AVAILABLE, started.availability());
        assertEquals(NOW, started.shiftStartedAt());
        assertEquals(2, started.version());

        Driver ended = started.endShift(LATER);

        assertEquals(Availability.OFFLINE, ended.availability());
        assertNull(ended.shiftStartedAt());
        assertEquals(3, ended.version());
        assertEquals(LATER, ended.updatedAt());
    }

    @ParameterizedTest
    @EnumSource(value = Availability.class, names = {"AVAILABLE", "BUSY"})
    void keepsTheShiftAlreadyStarted(Availability availability) {

        Driver onShift = onShift(AccountStatus.ACTIVE, availability);

        assertSame(onShift, onShift.startShift(LATER));
    }

    @Test
    void endsNothingWhenOffline() {

        Driver offline = driver(AccountStatus.ACTIVE);

        assertSame(offline, offline.endShift(LATER));
    }

    @Test
    void refusesToEndTheShiftDuringARoute() {
        assertThrows(DriverBusyException.class,
                () -> onShift(AccountStatus.ACTIVE, Availability.BUSY).endShift(LATER));
    }

    @Test
    void letsASuspendedDriverOnlyEndTheShift() {

        assertThrows(AccountSuspendedException.class,
                () -> driver(AccountStatus.SUSPENDED).startShift(NOW));

        assertEquals(Availability.OFFLINE,
                onShift(AccountStatus.SUSPENDED, Availability.AVAILABLE)
                        .endShift(LATER).availability());
    }

    @Test
    void keepsTheShiftWhenTheProfileChanges() {

        Driver updated = onShift(AccountStatus.ACTIVE, Availability.AVAILABLE)
                .update(IDENTITY, RABAT, VEHICLE, LATER);

        assertEquals(Availability.AVAILABLE, updated.availability());
        assertEquals(NOW, updated.shiftStartedAt());
    }
}

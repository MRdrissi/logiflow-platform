package com.logiflow.driver.domain.model;

import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class DriverRouteTest {

    private static final Instant LATER = NOW.plusSeconds(3600);

    private static final Driver OFFLINE = driver(AccountStatus.ACTIVE);
    private static final Driver AVAILABLE =
            onShift(AccountStatus.ACTIVE, Availability.AVAILABLE);
    private static final Driver BUSY = onShift(AccountStatus.ACTIVE, Availability.BUSY);

    @Test
    void isBusyDuringTheRouteAndKeepsTheShift() {

        Driver onRoute = AVAILABLE.startRoute(LATER);

        assertEquals(Availability.BUSY, onRoute.availability());
        assertEquals(NOW, onRoute.shiftStartedAt());
        assertEquals(2, onRoute.version());

        Driver back = onRoute.endRoute(LATER);

        assertEquals(Availability.AVAILABLE, back.availability());
        assertEquals(NOW, back.shiftStartedAt());
        assertEquals(3, back.version());
    }

    @Test
    void refusesARouteWithoutShift() {
        assertThrows(DriverOfflineException.class, () -> OFFLINE.startRoute(LATER));
    }

    @Test
    void ignoresRepeatedChanges() {
        assertSame(BUSY, BUSY.startRoute(LATER));
        assertSame(AVAILABLE, AVAILABLE.endRoute(LATER));
        assertSame(OFFLINE, OFFLINE.endRoute(LATER));
        assertSame(OFFLINE, OFFLINE.becomeUnavailable(LATER));
    }

    @ParameterizedTest
    @EnumSource(value = Availability.class, names = {"AVAILABLE", "BUSY"})
    void endsTheShiftWhenTheDriverBecomesUnavailable(Availability availability) {

        Driver unavailable = onShift(AccountStatus.ACTIVE, availability)
                .becomeUnavailable(LATER);

        assertEquals(Availability.OFFLINE, unavailable.availability());
        assertNull(unavailable.shiftStartedAt());
        assertEquals(AccountStatus.ACTIVE, unavailable.accountStatus());
        assertEquals(2, unavailable.version());
    }

    @Test
    void doesNotDependOnTheAccountStatus() {

        Driver suspended = onShift(AccountStatus.SUSPENDED, Availability.BUSY).endRoute(LATER);

        assertEquals(Availability.AVAILABLE, suspended.availability());
        assertEquals(AccountStatus.SUSPENDED, suspended.accountStatus());
    }
}

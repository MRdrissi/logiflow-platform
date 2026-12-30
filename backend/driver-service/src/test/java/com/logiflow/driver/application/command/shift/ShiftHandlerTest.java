package com.logiflow.driver.application.command.shift;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.shift.ParcelsAwaitingTransferException;
import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.incident.IncidentStore;
import com.logiflow.driver.domain.service.DriverEvents;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ShiftHandlerTest {

    private final DriverStore drivers = mock(DriverStore.class);

    private final IncidentStore incidents = mock(IncidentStore.class);

    private final DriverEvents events = mock(DriverEvents.class);

    private final ShiftHandler handler = new ShiftHandler(drivers, incidents,
            new AvailabilityChange(drivers, events, Clock.fixed(NOW, ZoneOffset.UTC)),
            TransactionOperations.withoutTransaction());

    private void stored(Driver driver) {
        when(drivers.findByAccount("account-1")).thenReturn(Optional.of(driver));
        when(drivers.lock(DRIVER_ID)).thenReturn(Optional.of(driver));
    }

    @Test
    void savesAndPublishesTheStartAndTheEnd() {

        stored(driver(AccountStatus.ACTIVE));
        Driver started = handler.start("account-1");

        assertEquals(NOW, started.shiftStartedAt());
        verify(drivers).update(started);
        verify(events).availabilityChanged(started, NOW);

        stored(started);
        Driver ended = handler.end("account-1");

        assertEquals(Availability.OFFLINE, ended.availability());
        verify(drivers).update(ended);
        verify(events).availabilityChanged(ended, NOW);
    }

    @Test
    void aDriverWithParcelsToTransferCannotStartAgain() {

        stored(driver(AccountStatus.ACTIVE));
        when(incidents.holdsParcelsToTransfer(DRIVER_ID)).thenReturn(true);

        assertThrows(ParcelsAwaitingTransferException.class, () -> handler.start("account-1"));
        verify(drivers, never()).update(any());
        verifyNoInteractions(events);
    }

    @Test
    void decidesFromTheLockedState() {

        stored(driver(AccountStatus.ACTIVE));
        when(drivers.lock(DRIVER_ID)).thenReturn(Optional.of(
                onShift(AccountStatus.ACTIVE, Availability.BUSY)));

        assertThrows(DriverBusyException.class, () -> handler.end("account-1"));
        verify(drivers, never()).update(any());
    }

    @Test
    void savesAndPublishesNothingWhenNothingChanges() {

        stored(onShift(AccountStatus.ACTIVE, Availability.AVAILABLE));

        assertEquals(1, handler.start("account-1").version());
        verify(drivers, never()).update(any());
        verifyNoInteractions(events);
    }

    @Test
    void refusesAnAccountWithoutProfile() {
        assertThrows(DriverNotFoundException.class, () -> handler.start("account-2"));
    }
}

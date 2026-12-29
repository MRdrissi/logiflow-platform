package com.logiflow.driver.application.command.shift;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.DriverEvents;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DriverActivityHandlerTest {

    private final DriverStore drivers = mock(DriverStore.class);

    private final DriverEvents events = mock(DriverEvents.class);

    private final DriverActivityHandler handler = new DriverActivityHandler(
            new AvailabilityChange(drivers, events, Clock.fixed(NOW, ZoneOffset.UTC)),
            TransactionOperations.withoutTransaction());

    private void stored(Availability availability) {
        when(drivers.lock(DRIVER_ID)).thenReturn(Optional.of(
                onShift(AccountStatus.ACTIVE, availability)));
    }

    @Test
    void savesAndPublishesEveryChange() {

        stored(Availability.AVAILABLE);
        Driver busy = handler.routeStarted(DRIVER_ID);

        stored(Availability.BUSY);
        Driver available = handler.routeEnded(DRIVER_ID);
        Driver offline = handler.becameUnavailable(DRIVER_ID);

        assertEquals(Availability.BUSY, busy.availability());
        assertEquals(Availability.AVAILABLE, available.availability());
        assertEquals(Availability.OFFLINE, offline.availability());

        for (Driver changed : List.of(busy, available, offline)) {
            verify(drivers).update(changed);
            verify(events).availabilityChanged(changed, NOW);
        }
    }

    @Test
    void savesAndPublishesNothingWhenNothingChanges() {

        stored(Availability.BUSY);
        handler.routeStarted(DRIVER_ID);

        verify(drivers, never()).update(any());
        verifyNoInteractions(events);
    }

    @Test
    void refusesAnUnknownDriver() {
        assertThrows(DriverNotFoundException.class, () -> handler.routeStarted(DRIVER_ID));
    }
}

package com.logiflow.driver.application.command.mission;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.exception.delivery.DeliveryInterruptedException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.domain.service.MissionEvents;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StartDropOffHandlerTest {

    private static final UUID MISSION_ID = UUID.randomUUID();
    private static final UUID ROUTE_ID = UUID.randomUUID();
    private static final UUID DELIVERY_ID = MISSION.deliveryId();
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 10);

    private final DriverStore drivers = mock(DriverStore.class);
    private final MissionStore missions = mock(MissionStore.class);
    private final RouteStore routes = mock(RouteStore.class);
    private final TransferStore transfers = mock(TransferStore.class);
    private final DriverActivityHandler activity = mock(DriverActivityHandler.class);
    private final MissionEvents events = mock(MissionEvents.class);

    private final StartDropOffHandler handler = new StartDropOffHandler(
            drivers, missions, routes, transfers, activity, events,
            TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeDriver() {
        Driver driver = driver(AccountStatus.ACTIVE);
        when(drivers.findByAccount("account-1")).thenReturn(Optional.of(driver));
        when(drivers.lock(DRIVER_ID)).thenReturn(Optional.of(driver));
    }

    private void stored(Mission mission) {
        when(missions.find(DRIVER_ID, DELIVERY_ID)).thenReturn(Optional.of(mission));
    }

    private static RouteStop stop(int rank, StopType type, UUID delivery, Instant completedAt) {
        return new RouteStop(rank, type, delivery, "LF-1", MISSION.pickup(),
                BigDecimal.ONE, BigDecimal.ONE, true, BigDecimal.ONE, null, completedAt);
    }

    private void route(RouteStop... stops) {
        when(routes.findCurrent(DRIVER_ID, TODAY)).thenReturn(Optional.of(
                new Route("RT-038", TODAY, 1, List.of(stops))));
    }

    private void parcelOnBoard() {
        route(stop(1, StopType.PICKUP, DELIVERY_ID, NOW), stop(2, StopType.DROP_OFF, DELIVERY_ID, null));
    }

    @Test
    void asksForTheDepartureWithTheParcelOnBoard() {

        Mission leaving = leavingForTheDropOff(NOW);
        when(missions.find(DRIVER_ID, DELIVERY_ID))
                .thenReturn(Optional.of(leavingForTheDropOff(null)))
                .thenReturn(Optional.of(leaving));
        when(missions.requestDropOff(DRIVER_ID, DELIVERY_ID, NOW))
                .thenReturn(new MissionStore.Departure(MISSION_ID, ROUTE_ID));
        parcelOnBoard();

        assertEquals(leaving, handler.handle("account-1", DELIVERY_ID));
        verify(events).dropOffRequested(MISSION_ID, DELIVERY_ID, DRIVER_ID, ROUTE_ID, NOW);
    }

    @Test
    void publishesNothingForARepeatedCommand() {

        Mission leaving = leavingForTheDropOff(NOW.minusSeconds(60));
        stored(leaving);

        assertEquals(leaving, handler.handle("account-1", DELIVERY_ID));
        verifyNoInteractions(activity, events);
    }

    @Test
    void refusesAParcelNotCollectedOrAnotherStopFirst() {

        stored(leavingForTheDropOff(null));
        assertThrows(StopNotNextException.class, () -> handler.handle("account-1", DELIVERY_ID));

        route(stop(1, StopType.PICKUP, DELIVERY_ID, null), stop(2, StopType.DROP_OFF, DELIVERY_ID, null));
        assertThrows(StopNotNextException.class, () -> handler.handle("account-1", DELIVERY_ID));

        route(stop(1, StopType.PICKUP, DELIVERY_ID, NOW), stop(2, StopType.PICKUP, UUID.randomUUID(), null),
                stop(3, StopType.DROP_OFF, DELIVERY_ID, null));
        assertThrows(StopNotNextException.class, () -> handler.handle("account-1", DELIVERY_ID));

        verifyNoInteractions(activity, events);
    }

    @Test
    void refusesAnotherDriver() {

        parcelOnBoard();
        assertThrows(MissionNotFoundException.class, () -> handler.handle("account-1", DELIVERY_ID));

        stored(mission(MissionStatus.REASSIGNED, NOW, NOW));
        assertThrows(MissionRemovedException.class, () -> handler.handle("account-1", DELIVERY_ID));

        verifyNoInteractions(activity, events);
    }

    @Test
    void waitsForTheResumptionAfterATransfer() {

        stored(leavingForTheDropOff(null));
        parcelOnBoard();
        when(transfers.find(DRIVER_ID, DELIVERY_ID)).thenReturn(
                Optional.of(transfer(Transfer.Role.RECEIVER, NOW, NOW)),
                Optional.of(transfer(Transfer.Role.RECEIVER, NOW, NOW, NOW)));
        when(missions.requestDropOff(DRIVER_ID, DELIVERY_ID, NOW))
                .thenReturn(new MissionStore.Departure(MISSION_ID, ROUTE_ID));

        assertThrows(DeliveryInterruptedException.class, () -> handler.handle("account-1", DELIVERY_ID));
        verifyNoInteractions(activity, events);

        handler.handle("account-1", DELIVERY_ID);
        verify(events).dropOffRequested(MISSION_ID, DELIVERY_ID, DRIVER_ID, ROUTE_ID, NOW);
    }

    @Test
    void waitsForTheAcknowledgementOfAnUpdatedRoute() {

        stored(leavingForTheDropOff(null));
        parcelOnBoard();
        when(transfers.awaitsAcknowledgement(DRIVER_ID)).thenReturn(true);

        assertThrows(RouteUpdateNotAcknowledgedException.class,
                () -> handler.handle("account-1", DELIVERY_ID));
        verifyNoInteractions(activity, events);
    }

    @Test
    void refusesADriverWhoIsNotOnShift() {

        stored(leavingForTheDropOff(null));
        parcelOnBoard();
        when(activity.routeStarted(DRIVER_ID)).thenThrow(new DriverOfflineException());

        assertThrows(DriverOfflineException.class, () -> handler.handle("account-1", DELIVERY_ID));
        verify(missions, never()).requestDropOff(any(), any(), any());
        verifyNoInteractions(events);
    }
}

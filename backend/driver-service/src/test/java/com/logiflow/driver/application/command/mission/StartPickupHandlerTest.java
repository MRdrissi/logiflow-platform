package com.logiflow.driver.application.command.mission;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotAcknowledgedException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.route.RouteNotStartedException;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StartPickupHandlerTest {

    private static final UUID MISSION_ID = UUID.randomUUID();
    private static final UUID ROUTE_ID = UUID.randomUUID();
    private static final UUID DELIVERY_ID = MISSION.deliveryId();

    private final DriverStore drivers = mock(DriverStore.class);
    private final MissionStore missions = mock(MissionStore.class);
    private final RouteStore routes = mock(RouteStore.class);
    private final TransferStore transfers = mock(TransferStore.class);
    private final DriverActivityHandler activity = mock(DriverActivityHandler.class);
    private final MissionEvents events = mock(MissionEvents.class);

    private final StartPickupHandler handler = new StartPickupHandler(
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

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 10);

    private void nextPickup(UUID delivery) {
        nextPickup(delivery, TODAY);
    }

    private void nextPickup(UUID delivery, LocalDate date) {
        when(routes.findCurrent(DRIVER_ID, TODAY))
                .thenReturn(Optional.of(new Route("RT-038", date, 1, List.of(
                        new RouteStop(1, StopType.PICKUP, delivery, "LF-1", MISSION.pickup(),
                                BigDecimal.ONE, BigDecimal.ONE, true, BigDecimal.ONE, null, null)))));
    }

    @Test
    void asksForTheDepartureAndStartsTheRoute() {

        Mission departing = departing(NOW);
        when(missions.find(DRIVER_ID, DELIVERY_ID))
                .thenReturn(Optional.of(mission(MissionStatus.ACKNOWLEDGED, NOW, null)))
                .thenReturn(Optional.of(departing));
        when(missions.requestPickup(DRIVER_ID, DELIVERY_ID, NOW))
                .thenReturn(new MissionStore.Departure(MISSION_ID, ROUTE_ID));
        nextPickup(DELIVERY_ID);

        assertEquals(departing, handler.handle("account-1", DELIVERY_ID));
        verify(activity).routeStarted(DRIVER_ID);
        verify(events).pickupRequested(MISSION_ID, DELIVERY_ID, DRIVER_ID, ROUTE_ID, NOW);
    }

    @Test
    void waitsForTheAcknowledgementOfAnUpdatedRoute() {

        stored(mission(MissionStatus.ACKNOWLEDGED, NOW, null));
        nextPickup(DELIVERY_ID);
        when(transfers.awaitsAcknowledgement(DRIVER_ID)).thenReturn(true);

        assertThrows(RouteUpdateNotAcknowledgedException.class,
                () -> handler.handle("account-1", DELIVERY_ID));
        verifyNoInteractions(activity, events);
    }

    @Test
    void publishesNothingForARepeatedCommand() {

        Mission departing = departing(NOW.minusSeconds(60));
        stored(departing);

        assertEquals(departing, handler.handle("account-1", DELIVERY_ID));
        verifyNoInteractions(activity, events);
    }

    @Test
    void refusesAMissionThatIsNotReady() {

        assertThrows(DriverNotFoundException.class,
                () -> handler.handle("account-2", DELIVERY_ID));
        assertThrows(MissionNotFoundException.class,
                () -> handler.handle("account-1", DELIVERY_ID));

        stored(mission(MissionStatus.CANCELLED, NOW, NOW));
        assertThrows(MissionRemovedException.class,
                () -> handler.handle("account-1", DELIVERY_ID));

        stored(MISSION);
        assertThrows(MissionNotAcknowledgedException.class,
                () -> handler.handle("account-1", DELIVERY_ID));

        verifyNoInteractions(activity, events);
    }

    @Test
    void refusesAnotherStopThanTheNextOne() {

        stored(mission(MissionStatus.ACKNOWLEDGED, NOW, null));
        assertThrows(StopNotNextException.class,
                () -> handler.handle("account-1", DELIVERY_ID));

        nextPickup(UUID.randomUUID());
        assertThrows(StopNotNextException.class,
                () -> handler.handle("account-1", DELIVERY_ID));

        verifyNoInteractions(activity, events);
    }

    @Test
    void refusesADepartureBeforeTheDayOfTheRoute() {

        stored(mission(MissionStatus.ACKNOWLEDGED, NOW, null));
        nextPickup(DELIVERY_ID, TODAY.plusDays(1));

        assertThrows(RouteNotStartedException.class,
                () -> handler.handle("account-1", DELIVERY_ID));
        verifyNoInteractions(activity, events);
    }

    // A route started the day before and not finished stays the current one.
    @Test
    void allowsTheNextPickupOfARouteStartedYesterday() {

        stored(mission(MissionStatus.ACKNOWLEDGED, NOW, null));
        nextPickup(DELIVERY_ID, TODAY.minusDays(1));
        when(missions.requestPickup(DRIVER_ID, DELIVERY_ID, NOW))
                .thenReturn(new MissionStore.Departure(MISSION_ID, ROUTE_ID));

        handler.handle("account-1", DELIVERY_ID);
        verify(events).pickupRequested(MISSION_ID, DELIVERY_ID, DRIVER_ID, ROUTE_ID, NOW);
    }

    @Test
    void refusesADriverWhoIsNotOnShift() {

        stored(mission(MissionStatus.ACKNOWLEDGED, NOW, null));
        nextPickup(DELIVERY_ID);
        when(activity.routeStarted(DRIVER_ID)).thenThrow(new DriverOfflineException());

        assertThrows(DriverOfflineException.class,
                () -> handler.handle("account-1", DELIVERY_ID));
        verify(missions, never()).requestPickup(any(), any(), any());
        verifyNoInteractions(events);
    }
}

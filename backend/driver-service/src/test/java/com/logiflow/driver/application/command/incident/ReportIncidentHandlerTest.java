package com.logiflow.driver.application.command.incident;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.incident.IdempotencyConflictException;
import com.logiflow.driver.domain.exception.mission.DriverNotArrivedException;
import com.logiflow.driver.domain.exception.mission.MissionCompletedException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.mission.WaitNotOverException;
import com.logiflow.driver.domain.exception.route.RouteNotFoundException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.incident.IncidentStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.service.IncidentEvents;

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
import java.util.Set;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportIncidentHandlerTest {

    private static final UUID KEY = UUID.randomUUID();
    private static final UUID DELIVERY_ID = MISSION.deliveryId();
    private static final UUID DELIVERED = UUID.randomUUID();
    private static final UUID PLANNED = UUID.randomUUID();
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 10);

    private final DriverStore drivers = mock(DriverStore.class);
    private final MissionStore missions = mock(MissionStore.class);
    private final RouteStore routes = mock(RouteStore.class);
    private final IncidentStore incidents = mock(IncidentStore.class);
    private final IncidentEvents events = mock(IncidentEvents.class);
    private final DriverActivityHandler activity = mock(DriverActivityHandler.class);

    private final ReportIncidentHandler handler = new ReportIncidentHandler(
            drivers, missions, routes, incidents, events, activity,
            TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));

    private final ReportIncident breakdown = new ReportIncident(
            KEY, IncidentScope.ROUTE, IncidentReason.VEHICLE_BREAKDOWN, null, null, null);
    private final ReportIncident failedHandover = new ReportIncident(
            KEY, IncidentScope.DELIVERY, IncidentReason.HANDOVER_FAILED, null, DELIVERY_ID, null);

    @BeforeEach
    void storeDriver() {
        Driver driver = driver(AccountStatus.ACTIVE);
        when(drivers.findByAccount("account-1")).thenReturn(Optional.of(driver));
        when(drivers.lock(DRIVER_ID)).thenReturn(Optional.of(driver));
    }

    // One parcel delivered, one on board and one to collect.
    private static Route route() {
        return new Route("RT-038", TODAY, 4, List.of(
                stop(1, StopType.PICKUP, DELIVERED, NOW), stop(2, StopType.DROP_OFF, DELIVERED, NOW),
                stop(3, StopType.PICKUP, DELIVERY_ID, NOW), stop(4, StopType.PICKUP, PLANNED, null),
                stop(5, StopType.DROP_OFF, DELIVERY_ID, null), stop(6, StopType.DROP_OFF, PLANNED, null)));
    }

    private static RouteStop stop(int rank, StopType type, UUID delivery, Instant completedAt) {
        return new RouteStop(rank, type, delivery, "LF-1", MISSION.pickup(),
                BigDecimal.ONE, BigDecimal.ONE, true, BigDecimal.ONE, null, completedAt);
    }

    private Incident saved(ReportIncident command, UUID driver) {
        return new Incident(KEY, "INC-014", command.scope(), command.reason(),
                command.description(), new Incident.Reporter(driver, "Omar", "Idrissi"),
                new Incident.Route(UUID.randomUUID(), "RT-038"), command.position(), NOW,
                List.of(new Incident.Operation(DELIVERY_ID, "LF-1", true)), List.of());
    }

    private void assertNothingSaved() {
        verify(incidents, never()).insert(any(), any(), any(), any(), any(), any());
        verifyNoInteractions(events, activity);
    }

    @Test
    void linksABreakdownToTheRemainingDeliveriesOfTheRoute() {

        Incident incident = saved(breakdown, DRIVER_ID);
        when(routes.findCurrent(DRIVER_ID, TODAY)).thenReturn(Optional.of(route()));
        when(incidents.insert(breakdown, DRIVER_ID, "RT-038",
                Set.of(DELIVERY_ID, PLANNED), Set.of(DELIVERY_ID), NOW)).thenReturn(incident);

        assertEquals(incident, handler.handle("account-1", breakdown));
        verify(events).reported(incident);
        verify(activity).becameUnavailable(DRIVER_ID);
    }

    @Test
    void linksOneDeliveryOnly() {

        Incident incident = saved(failedHandover, DRIVER_ID);
        when(missions.find(DRIVER_ID, DELIVERY_ID))
                .thenReturn(Optional.of(leavingForTheDropOff(NOW)));
        when(routes.find(DRIVER_ID, "RT-038")).thenReturn(Optional.of(route()));
        when(incidents.insert(failedHandover, DRIVER_ID, "RT-038",
                Set.of(DELIVERY_ID), Set.of(DELIVERY_ID), NOW)).thenReturn(incident);

        assertEquals(incident, handler.handle("account-1", failedHandover));
        verify(events).reported(incident);
        verifyNoInteractions(activity);
    }

    private void reachedDropOff(Instant at) {
        Mission mission = mock(Mission.class);
        when(mission.route()).thenReturn(MISSION.route());
        when(mission.pickupReachedAt()).thenReturn(NOW.minusSeconds(3600));
        when(mission.dropOffReachedAt()).thenReturn(at);
        when(missions.find(DRIVER_ID, DELIVERY_ID)).thenReturn(Optional.of(mission));
        when(routes.find(DRIVER_ID, "RT-038")).thenReturn(Optional.of(route()));
    }

    private static ReportIncident absence(IncidentReason reason) {
        return new ReportIncident(KEY, IncidentScope.DELIVERY, reason, null, DELIVERY_ID, null);
    }

    @Test
    void anAbsenceNeedsAnArrivalAndTenMinutes() {

        ReportIncident recipient = absence(IncidentReason.RECIPIENT_UNAVAILABLE);
        reachedDropOff(null);
        assertThrows(DriverNotArrivedException.class, () -> handler.handle("account-1", recipient));
        reachedDropOff(NOW.minusSeconds(599));
        assertThrows(WaitNotOverException.class, () -> handler.handle("account-1", recipient));
        // The parcel is collected: the sender is no longer expected.
        reachedDropOff(NOW.minusSeconds(600));
        assertThrows(DriverNotArrivedException.class,
                () -> handler.handle("account-1", absence(IncidentReason.SENDER_UNAVAILABLE)));
        assertNothingSaved();

        Incident incident = saved(recipient, DRIVER_ID);
        when(incidents.insert(recipient, DRIVER_ID, "RT-038",
                Set.of(DELIVERY_ID), Set.of(DELIVERY_ID), NOW)).thenReturn(incident);
        assertEquals(incident, handler.handle("account-1", recipient));
        verify(events).reported(incident);
        verifyNoInteractions(activity);
    }

    @Test
    void aRefusalNeedsAnArrivalAndNoWait() {

        ReportIncident refused = absence(IncidentReason.PARCEL_REFUSED);
        reachedDropOff(null);
        assertThrows(DriverNotArrivedException.class, () -> handler.handle("account-1", refused));
        reachedDropOff(NOW);
        handler.handle("account-1", refused);
        verify(incidents).insert(refused, DRIVER_ID, "RT-038", Set.of(DELIVERY_ID), Set.of(DELIVERY_ID), NOW);
    }

    @Test
    void theSenderIsExpectedAgainForAReturn() {

        reachedDropOff(NOW.minusSeconds(3600));
        Mission returning = missions.find(DRIVER_ID, DELIVERY_ID).orElseThrow();
        when(returning.returnRequiredAt()).thenReturn(NOW.minusSeconds(1800));
        when(returning.returnReachedAt()).thenReturn(NOW.minusSeconds(599));
        assertThrows(WaitNotOverException.class,
                () -> handler.handle("account-1", absence(IncidentReason.SENDER_UNAVAILABLE)));
        assertThrows(DriverNotArrivedException.class,
                () -> handler.handle("account-1", absence(IncidentReason.RECIPIENT_UNAVAILABLE)));
        assertNothingSaved();
    }

    @Test
    void publishesNothingForARepeatedReport() {

        Incident incident = saved(failedHandover, DRIVER_ID);
        when(incidents.find(KEY)).thenReturn(Optional.of(incident));

        assertEquals(incident, handler.handle("account-1", failedHandover));
        assertNothingSaved();
    }

    @Test
    void refusesAKeyUsedForAnotherReport() {

        when(incidents.find(KEY)).thenReturn(Optional.of(saved(failedHandover, DRIVER_ID)));
        assertThrows(IdempotencyConflictException.class,
                () -> handler.handle("account-1", breakdown));

        when(incidents.find(KEY)).thenReturn(Optional.of(saved(failedHandover, UUID.randomUUID())));
        assertThrows(IdempotencyConflictException.class,
                () -> handler.handle("account-1", failedHandover));
        assertNothingSaved();
    }

    @Test
    void refusesADeliveryThatIsNotACurrentMission() {

        assertThrows(MissionNotFoundException.class, () -> handler.handle("account-1", failedHandover));

        when(missions.find(DRIVER_ID, DELIVERY_ID))
                .thenReturn(Optional.of(mission(MissionStatus.REASSIGNED, NOW, NOW)));
        assertThrows(MissionRemovedException.class, () -> handler.handle("account-1", failedHandover));

        Mission completed = mock(Mission.class);
        when(completed.completedAt()).thenReturn(NOW);
        when(missions.find(DRIVER_ID, DELIVERY_ID)).thenReturn(Optional.of(completed));
        assertThrows(MissionCompletedException.class, () -> handler.handle("account-1", failedHandover));
        assertNothingSaved();
    }

    @Test
    void refusesABreakdownWithoutARouteOrADriver() {

        assertThrows(RouteNotFoundException.class, () -> handler.handle("account-1", breakdown));
        assertThrows(DriverNotFoundException.class, () -> handler.handle("unknown", breakdown));
        assertNothingSaved();
    }
}

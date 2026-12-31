package com.logiflow.driver.integration.assignment;

import com.logiflow.driver.application.command.incident.ReportIncidentHandler;
import com.logiflow.driver.application.command.mission.StartDropOffHandler;
import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.exception.mission.NextAttemptTooEarlyException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.IncidentEvents;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

// The sender or the recipient is absent: ten minutes, two attempts, on the same day.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
@Transactional
class AbsenceIT extends DeliveryScenario {

    private static final Instant ABSENT = Instant.parse("2027-01-11T11:10:00Z");
    private static final Instant NEXT = ABSENT.plus(Duration.ofMinutes(30));

    // The driver reports, then the delivery service answers with the failed attempt.
    private Incident absent(Map<String, Object> assignment, String operation, int attempt, int version, Instant at) {
        UUID key = randomUUID();
        new ReportIncidentHandler(drivers, missions, routes, incidents, mock(IncidentEvents.class), activity,
                transactions, Clock.fixed(at, ZoneOffset.UTC)).handle(omar.toString(),
                new ReportIncident(key, IncidentScope.DELIVERY, "PICKUP".equals(operation)
                        ? IncidentReason.SENDER_UNAVAILABLE : IncidentReason.RECIPIENT_UNAVAILABLE,
                        null, delivery, null));
        var body = new HashMap<>(assignment);
        body.put("operation", operation);
        body.put("attempt", attempt);
        handle(delivery, "DeliveryAttemptFailed", version, body, at);
        return incidents.find(key).orElseThrow();
    }

    private void startDropOff(Instant at) {
        new StartDropOffHandler(drivers, missions, routes, transfers, activity, missionEvents, transactions,
                Clock.fixed(at, ZoneOffset.UTC)).handle(omar.toString(), delivery);
    }

    private static Incident.Step last(Incident incident) {
        return incident.timeline().get(incident.timeline().size() - 1);
    }

    @Test
    void theDropOffIsTriedAgainLaterThenLeavesTheRouteWithTheParcelOnBoard() {
        var assignment = assign(delivery);
        activity.routeStarted(omar);
        execute(delivery, assignment, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryDropOffStarted", "DeliveryDropOffReached");

        var first = last(absent(assignment, "DROP_OFF", 1, 8, ABSENT));
        assertEquals(new Incident.Step(IncidentStepType.ATTEMPT_RESCHEDULED, ABSENT, delivery, null, 1, NEXT), first);
        assertEquals(1, mission(omar).failedAttempts());
        assertEquals(NEXT, mission(omar).nextAttemptAt());
        assertNull(mission(omar).dropOffReachedAt());
        assertNotNull(mission(omar).pickupReachedAt());
        var stop = route(omar).nextStop().orElseThrow();
        assertEquals(StopType.DROP_OFF, stop.type());
        assertFalse(stop.estimatedArrivalAt().isBefore(NEXT));

        assertThrows(NextAttemptTooEarlyException.class, () -> startDropOff(NEXT.minusSeconds(1)));
        startDropOff(NEXT);
        assertNotNull(mission(omar).dropOffRequestedAt());
        handle(delivery, "DeliveryDropOffStarted", 9, assignment, NEXT);
        handle(delivery, "DeliveryDropOffReached", 10, assignment, NEXT);

        Instant again = NEXT.plus(Duration.ofMinutes(10));
        var second = last(absent(assignment, "DROP_OFF", 2, 11, again));
        assertEquals(new Incident.Step(IncidentStepType.ATTEMPTS_EXHAUSTED, again, delivery, null, 2, null), second);
        // Omar keeps the parcel and stays busy until the system decides.
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(omar).status());
        assertEquals(1, route(omar).parcelsOnBoard().size());
        assertTrue(route(omar).nextStop().isEmpty());
        assertEquals(Availability.BUSY, drivers.find(omar).orElseThrow().availability());
        assertThrows(StopNotNextException.class, () -> startDropOff(again));
    }

    @Test
    void theOtherStopsComeBeforeTheNewAttemptOfAPickup() {
        var assignment = assign(delivery);
        var other = randomUUID();
        assign(other);
        execute(delivery, assignment, "DeliveryPickupStarted", "DeliveryPickupReached");
        absent(assignment, "PICKUP", 1, 5, ABSENT);

        var stops = route(omar).stops();
        assertEquals(4, stops.size());
        assertEquals(other, stops.get(0).deliveryId());
        assertTrue(stops.stream().filter(s -> s.deliveryId().equals(delivery))
                .noneMatch(s -> s.estimatedArrivalAt().isBefore(NEXT)));

        // The collection starts the count of the drop-off again.
        handle(delivery, "DeliveryPickupStarted", 6, assignment, NEXT);
        handle(delivery, "DeliveryPickupReached", 7, assignment, NEXT);
        handle(delivery, "DeliveryCollected", 8, assignment, NEXT);
        assertEquals(0, mission(omar).failedAttempts());
        assertNull(mission(omar).nextAttemptAt());
    }

    @Test
    void aSecondAbsenceAtThePickupLetsTheDriverGoOn() {
        var assignment = assign(delivery);
        var other = randomUUID();
        assign(other);
        execute(delivery, assignment, "DeliveryPickupStarted", "DeliveryPickupReached");
        absent(assignment, "PICKUP", 1, 5, ABSENT);
        handle(delivery, "DeliveryPickupStarted", 6, assignment, NEXT);
        handle(delivery, "DeliveryPickupReached", 7, assignment, NEXT);
        absent(assignment, "PICKUP", 2, 8, NEXT.plus(Duration.ofMinutes(10)));

        assertEquals(List.of(other, other), route(omar).stops().stream().map(s -> s.deliveryId()).toList());
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(omar).status());
        // A breakdown does not give a third attempt to another driver.
        jdbc.update("UPDATE DRIVERS SET AVAILABILITY = 'OFFLINE', SHIFT_STARTED_AT = NULL WHERE DRIVER_ID = ?",
                omar.toString());
        assertFalse(breakdowns.isAbandoned(delivery));
    }

    @Test
    void noAttemptIsPlannedForTheNextDay() {
        var assignment = assign(delivery);
        execute(delivery, assignment, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryDropOffStarted", "DeliveryDropOffReached");
        // A quarter of an hour before the end of the local day.
        Instant late = LocalDate.of(2027, 1, 12).atStartOfDay(DeliveryJob.ROUTE_ZONE).toInstant()
                .minus(Duration.ofMinutes(15));
        var step = last(absent(assignment, "DROP_OFF", 1, 8, late));
        assertEquals(IncidentStepType.ATTEMPTS_EXHAUSTED, step.type());
        assertEquals(1, step.attempt());
        assertNull(mission(omar).nextAttemptAt());
        assertTrue(route(omar).nextStop().isEmpty());
    }
}

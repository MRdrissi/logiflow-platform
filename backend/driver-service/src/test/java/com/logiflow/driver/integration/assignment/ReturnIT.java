package com.logiflow.driver.integration.assignment;

import com.logiflow.driver.application.command.mission.StartReturnHandler;
import com.logiflow.driver.domain.exception.mission.NextAttemptTooEarlyException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.model.assignment.DelayedReturn;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.repository.assignment.DelayedReturnStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

// INC-018 of the SFD: a parcel that cannot be handed over goes back to its sender.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
@Transactional
class ReturnIT extends DeliveryScenario {

    private static final Instant ABSENT = Instant.parse("2027-01-11T11:10:00Z");
    private static final Instant NEXT = ABSENT.plus(Duration.ofMinutes(30));
    private static final Instant LAST = NEXT.plus(Duration.ofMinutes(10));

    @Autowired DelayedReturnStore delayed;

    private Mission startReturn(Instant at) {
        return new StartReturnHandler(drivers, missions, routes, transfers, activity, missionEvents, transactions,
                Clock.fixed(at, ZoneOffset.UTC)).handle(omar.toString(), delivery);
    }

    private Map<String, Object> atDropOff() {
        var assignment = assign(delivery);
        activity.routeStarted(omar);
        execute(delivery, assignment, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryDropOffStarted", "DeliveryDropOffReached");
        return assignment;
    }

    // The recipient refuses the parcel.
    private Map<String, Object> refused() {
        var assignment = atDropOff();
        report(IncidentReason.PARCEL_REFUSED, ABSENT);
        handle(delivery, "DeliveryReturnRequired", 8, assignment, ABSENT);
        return assignment;
    }

    private List<IncidentStepType> steps(UUID incident) {
        return incidents.find(incident).orElseThrow().timeline().stream().map(Incident.Step::type).toList();
    }

    private Availability availability() {
        return drivers.find(omar).orElseThrow().availability();
    }

    private List<DelayedReturn> alerts(Instant now) {
        return delayed.findAll(now).stream().filter(d -> d.deliveryId().equals(delivery)).toList();
    }

    @Test
    void twoAbsencesOfTheRecipientEndWithTheReturnOfTheParcel() {
        var assignment = atDropOff();
        absent(assignment, "DROP_OFF", 1, 8, ABSENT);
        handle(delivery, "DeliveryDropOffStarted", 9, assignment, NEXT);
        handle(delivery, "DeliveryDropOffReached", 10, assignment, NEXT);
        var incident = absent(assignment, "DROP_OFF", 2, 11, LAST);
        assertThrows(StopNotNextException.class, () -> startReturn(LAST));

        handle(delivery, "DeliveryReturnRequired", 12, assignment, LAST);
        var stop = route(omar).nextStop().orElseThrow();
        assertEquals(StopType.RETURN, stop.type());
        assertEquals(mission(omar).pickup().address(), stop.place().address());
        assertEquals(new Mission.TimeWindow(LAST, DeliveryJob.endOfDay(LAST)), stop.place().timeWindow());
        assertEquals(1, route(omar).parcelsOnBoard().size());
        assertEquals(LAST, mission(omar).returnRequiredAt());
        assertEquals(0, mission(omar).failedAttempts());

        assertEquals(LAST, startReturn(LAST).returnRequestedAt());
        assertEquals(LAST, startReturn(LAST.plusSeconds(5)).returnRequestedAt());
        handle(delivery, "DeliveryReturnStarted", 13, assignment, LAST);
        handle(delivery, "DeliveryReturnReached", 14, assignment, LAST);
        // The parcel stays on board until the sender has given the code.
        assertEquals(1, route(omar).parcelsOnBoard().size());
        handle(delivery, "DeliveryReturned", 15, assignment, LAST);
        assertEquals(List.of(), route(omar).parcelsOnBoard());
        handle(delivery, "DeliveryFailed", 16, assignment, LAST);

        assertEquals(MissionStatus.FAILED, mission(omar).status());
        assertEquals(LAST, mission(omar).completedAt());
        assertEquals(Availability.AVAILABLE, availability());
        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.ATTEMPTS_EXHAUSTED,
                IncidentStepType.RETURN_PLANNED, IncidentStepType.DELIVERY_FAILED), steps(incident.id()));
        assertEquals(List.of(), alerts(LAST.plus(Duration.ofDays(2))));
    }

    @Test
    void theDriverKeepsServingTheOtherDeliveriesAfterARefusal() {
        var other = randomUUID();
        assign(other);
        refused();
        var stops = route(omar).stops().stream().filter(s -> !s.completed()).toList();
        assertEquals(3, stops.size());
        assertEquals(1, stops.stream().filter(s -> s.type() == StopType.RETURN
                && s.deliveryId().equals(delivery)).count());
        assertEquals(2, stops.stream().filter(s -> s.deliveryId().equals(other)).count());
        assertEquals(Availability.BUSY, availability());
    }

    @Test
    void theAdministrationIsAlertedWhenTheSenderIsAbsentTwice() {
        var assignment = refused();
        handle(delivery, "DeliveryReturnStarted", 9, assignment, ABSENT);
        handle(delivery, "DeliveryReturnReached", 10, assignment, ABSENT);
        Instant first = ABSENT.plus(Duration.ofMinutes(10));
        absent(assignment, "RETURN", 1, 11, first);
        Instant next = first.plus(Duration.ofMinutes(30));
        assertThrows(NextAttemptTooEarlyException.class, () -> startReturn(first));
        assertEquals(List.of(), alerts(first));

        startReturn(next);
        handle(delivery, "DeliveryReturnStarted", 12, assignment, next);
        handle(delivery, "DeliveryReturnReached", 13, assignment, next);
        Instant second = next.plus(Duration.ofMinutes(10));
        var incident = absent(assignment, "RETURN", 2, 14, second);

        // The driver keeps the parcel, and the return stays possible.
        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.ATTEMPT_RESCHEDULED), steps(incident.id()));
        assertEquals(StopType.RETURN, route(omar).nextStop().orElseThrow().type());
        assertEquals(1, route(omar).parcelsOnBoard().size());
        assertEquals(List.of(new DelayedReturn(delivery, mission(omar).reference(), city,
                new DelayedReturn.Holder(omar, "Omar", "Test"), ABSENT, 2,
                second.plus(Duration.ofMinutes(30)))), alerts(second));
        startReturn(second.plus(Duration.ofMinutes(30)));
    }

    @Test
    void aParcelStillOnBoardTheNextDayIsAnAlertToo() {
        refused();
        Instant midnight = DeliveryJob.endOfDay(ABSENT);
        assertEquals(List.of(), alerts(midnight.minusSeconds(1)));
        assertEquals(0, alerts(midnight).get(0).failedAttempts());
        assertEquals(StopType.RETURN, startReturnStop(midnight));
    }

    private StopType startReturnStop(Instant at) {
        startReturn(at);
        return route(omar).nextStop().orElseThrow().type();
    }

    @Test
    void aFailedPickupClosesTheMissionAndFreesTheDriver() {
        var assignment = assign(delivery);
        activity.routeStarted(omar);
        execute(delivery, assignment, "DeliveryPickupStarted", "DeliveryPickupReached");
        absent(assignment, "PICKUP", 1, 5, ABSENT);
        handle(delivery, "DeliveryPickupStarted", 6, assignment, NEXT);
        handle(delivery, "DeliveryPickupReached", 7, assignment, NEXT);
        var incident = absent(assignment, "PICKUP", 2, 8, LAST);
        assertEquals(Availability.BUSY, availability());

        handle(delivery, "DeliveryFailed", 9, assignment, LAST);
        assertEquals(MissionStatus.FAILED, mission(omar).status());
        assertNull(mission(omar).returnRequiredAt());
        // No stop of the route was executed.
        assertEquals(Availability.AVAILABLE, availability());
        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.ATTEMPTS_EXHAUSTED,
                IncidentStepType.DELIVERY_FAILED), steps(incident.id()));
    }

    // The decisions follow the report of the parcel, not a later one that decided nothing.
    @Test
    void theClosureIsWrittenOnTheIncidentThatCausedIt() {
        var assignment = atDropOff();
        var incident = report(IncidentReason.HANDOVER_FAILED, ABSENT);
        handle(delivery, "DeliveryReturnRequired", 8, assignment, ABSENT);
        handle(delivery, "DeliveryReturnStarted", 9, assignment, NEXT);
        var ignored = report(IncidentReason.PARCEL_NOT_COMPLIANT, NEXT);
        handle(delivery, "DeliveryReturnReached", 10, assignment, LAST);
        handle(delivery, "DeliveryReturned", 11, assignment, LAST);
        handle(delivery, "DeliveryFailed", 12, assignment, LAST);

        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.RETURN_PLANNED,
                IncidentStepType.DELIVERY_FAILED), steps(incident));
        assertEquals(List.of(IncidentStepType.REPORTED), steps(ignored));
    }

    // Another driver would take the parcel to its sender, not to the recipient.
    @Test
    void theJobGoesBackToTheSender() {
        refused();
        var job = assignments.job(delivery);
        assertEquals(job.pickup().address(), job.returnTo().address());
        assertEquals(DeliveryJob.endOfDay(ABSENT), job.returnTo().timeWindow().endAt());
        assertEquals(StopType.RETURN, job.stops("mission").get(1).type());
    }
}

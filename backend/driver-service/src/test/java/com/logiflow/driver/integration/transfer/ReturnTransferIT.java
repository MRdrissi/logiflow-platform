package com.logiflow.driver.integration.transfer;

import com.logiflow.driver.application.command.mission.StartReturnHandler;
import com.logiflow.driver.application.command.transfer.TransferHandler;
import com.logiflow.driver.domain.exception.delivery.DeliveryInterruptedException;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.assignment.DelayedReturnStore;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.integration.assignment.DeliveryScenario;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// A return and a breakdown on the same delivery: the parcel goes back to the real sender,
// whoever holds it, and never to the meeting point.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
@Transactional
class ReturnTransferIT extends DeliveryScenario {

    private static final Instant REFUSAL = BREAKDOWN.minusSeconds(60);
    private static final Instant RECEIPT = BREAKDOWN.plusSeconds(600);

    @Autowired DelayedReturnStore delayed;

    private final MissionEvents events = mock(MissionEvents.class);

    private Map<String, Object> atDropOff() {
        var assignment = assign(delivery);
        activity.routeStarted(omar);
        execute(delivery, assignment, "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
                "DeliveryDropOffStarted", "DeliveryDropOffReached");
        return assignment;
    }

    // Both drivers confirm, then the delivery service resumes the delivery.
    private Receipt exchange(UUID receiver) {
        var handler = new TransferHandler(drivers, transfers, routes, activity, events, transactions,
                Clock.fixed(RECEIPT, ZoneOffset.UTC));
        missions.acknowledgeTransfer(receiver, delivery, RECEIPT);
        handler.confirmHandover(omar.toString(), delivery);
        assertEquals(Transfer.Status.COMPLETED, handler.confirmReceipt(receiver.toString(), delivery).status());
        var receipt = ArgumentCaptor.forClass(Receipt.class);
        verify(events).transferConfirmed(eq(delivery), receipt.capture(), any());
        return receipt.getValue();
    }

    private void resume(Receipt receipt, int version) {
        handle(delivery, "DeliveryResumed", version, Map.of(
                "previousDriverId", receipt.previousDriverId(), "previousRouteId", receipt.previousRouteId(),
                "driverId", receipt.driverId(), "routeId", receipt.routeId(),
                "estimatedArrivalAt", receipt.estimatedArrivalAt().toString()), RECEIPT);
    }

    private Mission startReturn(UUID driver) {
        return new StartReturnHandler(drivers, missions, routes, transfers, activity, missionEvents, transactions,
                Clock.fixed(RECEIPT.plusSeconds(60), ZoneOffset.UTC)).handle(driver.toString(), delivery);
    }

    private void assertReturnToTheSender(RouteStop stop) {
        assertEquals(StopType.RETURN, stop.type());
        assertEquals(assignments.job(delivery).pickup().address(), stop.place().address());
        assertEquals("Street", stop.place().address().street());
    }

    private List<IncidentStepType> steps(UUID incident) {
        return incidents.find(incident).orElseThrow().timeline().stream().map(Incident.Step::type).toList();
    }

    @Test
    void theReceiverOfAReturningParcelTakesItToTheSender() {
        var assignment = atDropOff();
        var refusal = report(IncidentReason.PARCEL_REFUSED, REFUSAL);
        handle(delivery, "DeliveryReturnRequired", 8, assignment, REFUSAL);
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        interrupt(9, BREAKDOWN);

        var planned = route(sara).stops();
        assertEquals(StopType.PICKUP, planned.get(0).type());
        assertNotEquals("Street", planned.get(0).place().address().street());
        assertReturnToTheSender(planned.get(1));
        // The mission still tells the recipient, and since when the parcel must come back.
        assertEquals(mission(omar).destination().address(), mission(sara).destination().address());
        assertEquals(REFUSAL, mission(sara).returnRequiredAt());

        var receipt = exchange(sara);
        assertReturnToTheSender(route(sara).nextStop().orElseThrow());
        assertEquals(route(sara).nextStop().orElseThrow().estimatedArrivalAt(), receipt.estimatedArrivalAt());
        assertThrows(DeliveryInterruptedException.class, () -> startReturn(sara));
        resume(receipt, 10);
        assertNotNull(startReturn(sara).returnRequestedAt());

        // The alert names the driver who now has the parcel.
        var alert = delayed.findAll(DeliveryJob.endOfDay(BREAKDOWN)).stream()
                .filter(d -> d.deliveryId().equals(delivery)).findFirst().orElseThrow();
        assertEquals(sara, alert.driver().driverId());
        assertEquals(city, alert.city());

        Map<String, Object> next = Map.of("driverId", sara, "routeId", receipt.routeId());
        int version = 11;
        for (String type : List.of("DeliveryReturnStarted", "DeliveryReturnReached", "DeliveryReturned",
                "DeliveryFailed")) {
            handle(delivery, type, version++, next, RECEIPT.plusSeconds(120));
        }
        assertEquals(MissionStatus.FAILED, mission(sara).status());
        assertEquals(MissionStatus.REASSIGNED, mission(omar).status());
        assertEquals(List.of(), route(sara).parcelsOnBoard());
        assertEquals(Availability.AVAILABLE, drivers.find(sara).orElseThrow().availability());
        // Omar reported the refusal: its timeline ends with the closure.
        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.RETURN_PLANNED,
                IncidentStepType.DELIVERY_FAILED), steps(refusal));
    }

    @Test
    void aParcelRefusedAfterATransferGoesBackToTheSender() {
        collect();
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);
        var receipt = exchange(sara);
        resume(receipt, 7);
        Map<String, Object> assignment = Map.of("driverId", sara, "routeId", receipt.routeId());
        var arrival = RECEIPT.plusSeconds(600);
        handle(delivery, "DeliveryDropOffStarted", 8, assignment, RECEIPT);
        handle(delivery, "DeliveryDropOffReached", 9, assignment, arrival);
        report(sara, IncidentReason.PARCEL_REFUSED, arrival.plusSeconds(60));
        handle(delivery, "DeliveryReturnRequired", 10, assignment, arrival.plusSeconds(60));

        assertReturnToTheSender(route(sara).nextStop().orElseThrow());
        assertNotEquals("Street", mission(sara).pickup().address().street());
        assertEquals(1, route(sara).parcelsOnBoard().size());
    }

    // The last absence and the breakdown are reported before the return is decided.
    @Test
    void theSearchWaitsForTheReturnDecision() {
        var assignment = atDropOff();
        var sara = driver("Sara");
        report(IncidentReason.RECIPIENT_UNAVAILABLE, BREAKDOWN);
        breakDown(omar, HAY_RIAD);
        var failure = new HashMap<>(assignment);
        failure.put("operation", "DROP_OFF");
        failure.put("attempt", 2);
        handle(delivery, "DeliveryAttemptFailed", 8, failure, BREAKDOWN);
        verify(published).attemptsExhausted(any(), eq(delivery), eq(omar), any(), any());
        interrupt(9, BREAKDOWN);
        retryAt(BREAKDOWN.plusSeconds(60));
        assertTrue(missions.find(sara, delivery).isEmpty());

        handle(delivery, "DeliveryReturnRequired", 10, assignment, BREAKDOWN.plus(Duration.ofMinutes(2)));
        retryAt(BREAKDOWN.plus(Duration.ofMinutes(3)));
        assertEquals(MissionStatus.INCOMING, mission(sara).status());
        assertReturnToTheSender(route(sara).stops().get(1));
        exchange(sara);
        assertReturnToTheSender(route(sara).nextStop().orElseThrow());
    }
}

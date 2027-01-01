package com.logiflow.driver.integration.transfer;

import com.logiflow.driver.application.command.mission.StartDropOffHandler;
import com.logiflow.driver.application.command.transfer.TransferHandler;
import com.logiflow.driver.domain.exception.delivery.DeliveryInterruptedException;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.transfer.HandoverNotConfirmedException;
import com.logiflow.driver.domain.exception.transfer.TransferNotFoundException;
import com.logiflow.driver.domain.exception.transfer.TransferWithoutReceiverException;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.integration.assignment.DeliveryScenario;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// INC-014 of the SFD: Omar gives the parcel to Sara, and both confirm.
// Each test has its own depot and is rolled back.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
@Transactional
class TransferIT extends DeliveryScenario {

    private static final Instant HANDOVER = BREAKDOWN.plusSeconds(600);
    private static final Instant RECEIPT = HANDOVER.plusSeconds(60);

    private final MissionEvents events = mock(MissionEvents.class);

    private TransferHandler at(Instant now) {
        return new TransferHandler(drivers, transfers, routes, activity, events, transactions,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private Transfer handOver(UUID driver, Instant now) {
        return at(now).confirmHandover(driver.toString(), delivery);
    }

    private Transfer receive(UUID driver, Instant now) {
        missions.acknowledgeTransfer(driver, delivery, now);
        return at(now).confirmReceipt(driver.toString(), delivery);
    }

    private int parcels(UUID driver) {
        return works.find(List.of(driver), MISSION.route().date()).get(driver).load().parcelCount();
    }

    @Test
    void theParcelChangesHandsOnceWithTheReceipt() {
        collect();
        var sara = driver("Sara");
        breakDown(omar, null);
        interrupt(6, BREAKDOWN);

        // The order and the identities count. Nobody confirms for another driver.
        assertThrows(HandoverNotConfirmedException.class, () -> receive(sara, HANDOVER));
        assertThrows(TransferNotFoundException.class, () -> handOver(sara, HANDOVER));
        assertThrows(TransferNotFoundException.class, () -> receive(omar, HANDOVER));
        var karim = driver("Karim");
        assertThrows(TransferNotFoundException.class, () -> handOver(karim, HANDOVER));
        assertThrows(TransferNotFoundException.class, () -> receive(karim, HANDOVER));

        var given = handOver(omar, HANDOVER);
        assertEquals(Transfer.Status.AWAITING_RECEIPT, given.status());
        assertEquals(HANDOVER, given.handedOverAt());
        assertEquals(given, handOver(omar, RECEIPT));

        // Omar is still in charge of the parcel.
        assertEquals(1, parcels(omar));
        assertEquals(0, parcels(sara));
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(omar).status());
        assertEquals(MissionStatus.INCOMING, mission(sara).status());
        assertTrue(incidents.holdsParcelsToTransfer(omar));
        // One confirmation is not enough: the delivery stays interrupted.
        verifyNoInteractions(events);

        var received = receive(sara, RECEIPT);
        assertEquals(Transfer.Status.COMPLETED, received.status());
        assertEquals(RECEIPT, received.receivedAt());

        assertEquals(0, parcels(omar));
        assertEquals(1, parcels(sara));
        assertEquals(MissionStatus.REASSIGNED, mission(omar).status());
        assertEquals(RECEIPT, mission(omar).removedAt());
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(sara).status());
        assertEquals(List.of(), route(omar).stops());
        assertEquals(1, route(sara).parcelsOnBoard().size());
        assertEquals(StopType.DROP_OFF, route(sara).nextStop().orElseThrow().type());
        assertEquals(Availability.BUSY, drivers.find(sara).orElseThrow().availability());
        assertFalse(incidents.holdsParcelsToTransfer(omar));
        assertEquals(List.of(), transfers.findPending(omar));
        assertEquals(List.of(), transfers.findPending(sara));

        // Repeated confirmations change nothing.
        var route = route(sara);
        assertEquals(received, receive(sara, RECEIPT.plusSeconds(60)));
        assertEquals(RECEIPT, handOver(omar, RECEIPT.plusSeconds(60)).receivedAt());
        assertEquals(route, route(sara));
        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.TRANSFER_OPENED,
                IncidentStepType.TRANSFER_ASSIGNED, IncidentStepType.HANDOVER_CONFIRMED,
                IncidentStepType.RECEIPT_CONFIRMED), timeline().stream().map(Incident.Step::type).toList());
        assertEquals(omar, timeline().get(3).driver().driverId());
        assertEquals(sara, timeline().get(4).driver().driverId());

        // The meeting point is still known for another parcel of the same vehicle.
        var routeId = UUID.fromString(jdbc.queryForObject(
                "SELECT ROUTE_ID FROM ROUTES WHERE DRIVER_ID = ?", String.class, omar.toString()));
        assertEquals("Street", breakdowns.meetingPoint(breakdowns.latest(routeId).orElseThrow(),
                route(omar).reference(), assignments.job(delivery).pickup().address()).street());
    }

    @Test
    void theReceiverAcknowledgesTheUpdatedRouteFirst() {
        collect();
        var sara = driver("Sara");
        assertFalse(transfers.awaitsAcknowledgement(sara));
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);
        handOver(omar, HANDOVER);

        assertTrue(transfers.awaitsAcknowledgement(sara));
        assertFalse(route(sara).nextStop().orElseThrow().acknowledged());
        assertThrows(RouteUpdateNotAcknowledgedException.class,
                () -> at(HANDOVER).confirmReceipt(sara.toString(), delivery));

        // Recorded once. The mission still waits for the parcel.
        missions.acknowledgeTransfer(sara, delivery, HANDOVER);
        missions.acknowledgeTransfer(sara, delivery, RECEIPT);
        assertFalse(transfers.awaitsAcknowledgement(sara));
        assertTrue(route(sara).nextStop().orElseThrow().acknowledged());
        assertEquals(MissionStatus.INCOMING, mission(sara).status());
        assertEquals(HANDOVER, mission(sara).acknowledgedAt());

        // The receipt keeps the time of the acknowledgement.
        at(RECEIPT).confirmReceipt(sara.toString(), delivery);
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(sara).status());
        assertEquals(HANDOVER, mission(sara).acknowledgedAt());
    }

    @Test
    void theReceiverLeavesOnceTheDeliveryHasResumed() {
        collect();
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);
        handOver(omar, HANDOVER);
        receive(sara, RECEIPT);
        receive(sara, RECEIPT.plusSeconds(60));

        var captured = ArgumentCaptor.forClass(Receipt.class);
        verify(events, times(1)).transferConfirmed(eq(delivery), captured.capture(), eq(RECEIPT));
        var receipt = captured.getValue();
        assertEquals(omar, receipt.previousDriverId());
        assertEquals(sara, receipt.driverId());
        assertEquals(route(sara).nextStop().orElseThrow().estimatedArrivalAt(), receipt.estimatedArrivalAt());
        assertTrue(receipt.estimatedArrivalAt().isAfter(RECEIPT));
        // The real message is accepted by the queue. It is rolled back with the test.
        missionEvents.transferConfirmed(delivery, receipt, RECEIPT);

        var departure = new StartDropOffHandler(drivers, missions, routes, transfers, activity,
                missionEvents, transactions, Clock.fixed(RECEIPT.plusSeconds(120), ZoneOffset.UTC));
        assertThrows(DeliveryInterruptedException.class, () -> departure.handle(sara.toString(), delivery));
        assertNull(transfers.find(sara, delivery).orElseThrow().resumedAt());

        // The same event received twice is applied once.
        var resumed = Map.of("previousDriverId", omar, "previousRouteId", receipt.previousRouteId(),
                "driverId", sara, "routeId", receipt.routeId(),
                "estimatedArrivalAt", receipt.estimatedArrivalAt().toString());
        handle(delivery, "DeliveryResumed", 7, resumed, RECEIPT.plusSeconds(60));
        handle(delivery, "DeliveryResumed", 7, resumed, RECEIPT.plusSeconds(90));
        assertEquals(RECEIPT.plusSeconds(60), transfers.find(sara, delivery).orElseThrow().resumedAt());

        assertEquals(RECEIPT.plusSeconds(120),
                departure.handle(sara.toString(), delivery).dropOffRequestedAt());
    }

    @Test
    void anotherReceiverNeedsAnotherHandover() {
        collect();
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);
        assertThrows(TransferWithoutReceiverException.class, () -> handOver(omar, HANDOVER));

        var sara = driver("Sara");
        retryAt(BREAKDOWN.plusSeconds(60));
        handOver(omar, HANDOVER);
        breakDown(sara, HAY_RIAD);
        var karim = driver("Karim");
        retryAt(RECEIPT);

        var transfer = transfers.findPending(omar).get(0);
        assertEquals("Karim", transfer.to().firstName());
        assertEquals(Transfer.Status.AWAITING_HANDOVER, transfer.status());
        assertNull(transfer.handedOverAt());
        assertThrows(TransferNotFoundException.class, () -> receive(sara, RECEIPT));
        assertThrows(HandoverNotConfirmedException.class, () -> receive(karim, RECEIPT));

        handOver(omar, RECEIPT);
        assertEquals(Transfer.Status.COMPLETED, receive(karim, RECEIPT).status());
        assertEquals(1, parcels(karim));
    }

    @Test
    void theReceiverKeepsTheAttemptsOfTheDelivery() {
        collect();
        var next = RECEIPT.plusSeconds(1200);
        jdbc.update("UPDATE MISSIONS SET FAILED_ATTEMPTS = 1, NEXT_ATTEMPT_AT = ? WHERE DELIVERY_ID = ?",
                next.atOffset(ZoneOffset.UTC), delivery.toString());
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);
        handOver(omar, HANDOVER);
        receive(sara, RECEIPT);

        assertEquals(1, mission(sara).failedAttempts());
        assertEquals(next, mission(sara).nextAttemptAt());
    }
}

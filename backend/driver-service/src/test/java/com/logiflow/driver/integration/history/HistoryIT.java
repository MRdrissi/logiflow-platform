package com.logiflow.driver.integration.history;

import com.logiflow.driver.application.command.transfer.TransferHandler;
import com.logiflow.driver.application.query.history.HistoryQueries;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.model.history.HistoryEntry;
import com.logiflow.driver.domain.model.history.HistoryOutcome;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.history.HistoryFilter;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.dto.history.HistoryPage;
import com.logiflow.driver.integration.assignment.DeliveryScenario;
import com.logiflow.driver.support.MissionRows;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

// DRV-08 with the breakdown of INC-014: Omar gives the parcel to Sara, who delivers it.
// Each test has its own depot and is rolled back.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
@Transactional
class HistoryIT extends DeliveryScenario {

    private static final Instant RECEIPT = BREAKDOWN.plusSeconds(600);
    private static final Instant DELIVERED = RECEIPT.plusSeconds(1800);
    private static final LocalDate DAY = LocalDate.of(2027, 1, 11);

    @Autowired
    private HistoryQueries history;

    private HistoryPage list(UUID driver, String search, LocalDate from, LocalDate to, HistoryOutcome outcome) {
        return history.list(driver.toString(), new HistoryFilter(0, 20, search, from, to, outcome));
    }

    private HistoryPage all(UUID driver) {
        return list(driver, null, null, null, null);
    }

    private Receipt exchange(UUID receiver) {
        var events = mock(MissionEvents.class);
        var handler = new TransferHandler(drivers, transfers, routes, activity, events, transactions,
                Clock.fixed(RECEIPT, ZoneOffset.UTC));
        missions.acknowledgeTransfer(receiver, delivery, RECEIPT);
        handler.confirmHandover(omar.toString(), delivery);
        handler.confirmReceipt(receiver.toString(), delivery);
        var receipt = ArgumentCaptor.forClass(Receipt.class);
        verify(events).transferConfirmed(eq(delivery), receipt.capture(), any());
        return receipt.getValue();
    }

    private void deliver(Receipt receipt) {
        handle(delivery, "DeliveryResumed", 7, Map.of(
                "previousDriverId", receipt.previousDriverId(), "previousRouteId", receipt.previousRouteId(),
                "driverId", receipt.driverId(), "routeId", receipt.routeId(),
                "estimatedArrivalAt", receipt.estimatedArrivalAt().toString()), RECEIPT);
        Map<String, Object> assignment = Map.of("driverId", receipt.driverId(), "routeId", receipt.routeId());
        int version = 8;
        for (String type : List.of("DeliveryDropOffStarted", "DeliveryDropOffReached",
                "DeliveryRecipientVerified", "DeliveryCompleted")) {
            handle(delivery, type, version++, assignment, DELIVERED);
        }
    }

    @Test
    void eachDriverFindsOnlyTheirOwnPart() {
        collect();
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);
        // Nothing has ended yet.
        assertEquals(0, all(omar).totalElements());
        assertThrows(MissionNotFoundException.class, () -> history.detail(omar.toString(), delivery));

        var receipt = exchange(sara);
        assertEquals(0, all(sara).totalElements());
        deliver(receipt);

        // The only delivery of the route of Omar left it: no route was completed.
        var given = all(omar);
        assertEquals(1, given.totalElements());
        assertEquals(HistoryOutcome.TRANSFERRED, given.content().get(0).outcome());
        assertEquals(RECEIPT, given.content().get(0).endedAt());
        var detail = history.detail(omar.toString(), delivery);
        assertEquals(List.of(IncidentReason.VEHICLE_BREAKDOWN),
                detail.incidents().stream().map(incident -> incident.reason()).toList());
        assertEquals(Transfer.Role.SENDER, detail.transfer().role());
        assertEquals("Sara", detail.transfer().to().firstName());

        var received = all(sara);
        assertEquals(2, received.totalElements());
        var entries = received.content().stream()
                .collect(Collectors.toMap(HistoryEntry::type, entry -> entry));
        assertEquals(HistoryOutcome.COMPLETED, entries.get(HistoryEntry.Type.DELIVERY).outcome());
        assertEquals(DELIVERED, entries.get(HistoryEntry.Type.DELIVERY).endedAt());
        assertEquals(2, entries.get(HistoryEntry.Type.ROUTE).completedStops());
        assertNull(entries.get(HistoryEntry.Type.ROUTE).deliveryId());
        // Omar made the report: Sara only sees the transfer.
        var own = history.detail(sara.toString(), delivery);
        assertEquals(List.of(), own.incidents());
        assertEquals(Transfer.Role.RECEIVER, own.transfer().role());

        var karim = driver("Karim");
        assertEquals(0, all(karim).totalElements());
        assertThrows(MissionNotFoundException.class, () -> history.detail(karim.toString(), delivery));

        // Neither the addresses, the meeting point nor the position of the breakdown.
        String json = JsonMapper.builder().build().writeValueAsString(List.of(given, received, detail, own));
        for (String hidden : List.of("street", "Street", "Avenue", "latitude", "34.0", "Meeting", "+212")) {
            assertFalse(json.contains(hidden), hidden);
        }
    }

    @Test
    void theFiltersCombine() {
        collect();
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);
        deliver(exchange(sara));
        String reference = mission(sara).reference();

        assertEquals(1, list(sara, reference.toLowerCase(), DAY, DAY, HistoryOutcome.COMPLETED).totalElements());
        assertEquals(1, list(sara, mission(sara).route().reference(), null, null, null).totalElements());
        assertEquals(2, list(sara, " ", DAY, null, HistoryOutcome.COMPLETED).totalElements());
        assertEquals(0, list(sara, reference, DAY.plusDays(1), null, null).totalElements());
        assertEquals(0, list(sara, reference, null, DAY.minusDays(1), null).totalElements());
        assertEquals(0, list(sara, reference, null, null, HistoryOutcome.FAILED).totalElements());
        assertEquals(0, list(sara, "%", null, null, null).totalElements());

        var second = history.list(sara.toString(), new HistoryFilter(1, 1, null, null, null, null));
        assertEquals(1, second.content().size());
        assertEquals(2, second.totalPages());
        assertEquals(List.of(), history.list(sara.toString(),
                new HistoryFilter(2, 1, null, null, null, null)).content());
    }

    @Test
    void theOtherOutcomesAndTheMoroccanDay() {
        UUID failed = UUID.randomUUID();
        MissionRows.insert(jdbc, omar, failed, "LF-FAILED", MissionStatus.ACKNOWLEDGED, BREAKDOWN, BREAKDOWN);
        // Already 11 July in Morocco. A past date does not depend on the JDK time zone data.
        jdbc.update("UPDATE MISSIONS SET STATUS = 'FAILED', COMPLETED_AT = ? WHERE DELIVERY_ID = ?",
                Instant.parse("2025-07-10T23:30:00Z").atOffset(ZoneOffset.UTC), failed.toString());
        MissionRows.insert(jdbc, omar, UUID.randomUUID(), "LF-CANCELLED", MissionStatus.CANCELLED,
                BREAKDOWN, BREAKDOWN);
        // Taken back, then given again: only the latest assignment counts.
        UUID again = UUID.randomUUID();
        MissionRows.insert(jdbc, omar, again, "LF-AGAIN", MissionStatus.REASSIGNED, BREAKDOWN, BREAKDOWN);
        MissionRows.insert(jdbc, omar, UUID.randomUUID(), "LF-MOVED", MissionStatus.REASSIGNED,
                BREAKDOWN, BREAKDOWN);
        MissionRows.insert(jdbc, omar, again, "LF-AGAIN", MissionStatus.ASSIGNED, BREAKDOWN,
                BREAKDOWN.plusSeconds(60));

        assertEquals(Map.of("LF-FAILED", HistoryOutcome.FAILED, "LF-CANCELLED", HistoryOutcome.CANCELLED,
                "LF-MOVED", HistoryOutcome.REASSIGNED), all(omar).content().stream()
                .collect(Collectors.toMap(HistoryEntry::reference, HistoryEntry::outcome)));

        var july = LocalDate.of(2025, 7, 11);
        assertEquals(1, list(omar, null, july, july, null).totalElements());
        assertEquals(0, list(omar, null, null, july.minusDays(1), null).totalElements());
    }
}

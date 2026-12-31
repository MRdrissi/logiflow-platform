package com.logiflow.driver.integration.assignment;

import com.logiflow.driver.application.command.incident.ReportIncidentHandler;
import com.logiflow.driver.application.command.mission.StartPickupHandler;
import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.activity.CurrentWork;
import com.logiflow.driver.domain.model.assignment.UnassignedDelivery;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.assignment.UnassignedDeliveryStore;
import com.logiflow.driver.domain.repository.incident.IncidentStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.service.IncidentEvents;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.domain.service.assignment.DriverSelection;
import com.logiflow.driver.infrastructure.messaging.AssignmentPublisher;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;
import com.logiflow.driver.infrastructure.messaging.assignment.AssignmentProposer;
import com.logiflow.driver.infrastructure.messaging.assignment.AssignmentRetry;
import com.logiflow.driver.infrastructure.messaging.consumer.DeliveryAssignmentHandler;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;
import com.logiflow.driver.infrastructure.persistence.BreakdownStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// INC-014 of the SFD: Omar breaks down and Sara takes over, without any administrator.
// Each test has its own depot and is rolled back.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
@Transactional
class BreakdownIT extends DeliveryScenario {
    private void breakDown(UUID driver, Incident.Position position) {
        new ReportIncidentHandler(drivers, missions, routes, incidents, mock(IncidentEvents.class), activity,
                transactions, Clock.fixed(BREAKDOWN, ZoneOffset.UTC)).handle(driver.toString(),
                new ReportIncident(randomUUID(), IncidentScope.ROUTE, IncidentReason.VEHICLE_BREAKDOWN,
                        null, null, position));
    }

    private List<Incident.Step> timeline() {
        String id = jdbc.queryForObject("SELECT INCIDENT_ID FROM INCIDENTS WHERE DRIVER_ID = ?",
                String.class, omar.toString());
        return incidents.find(UUID.fromString(id)).orElseThrow().timeline();
    }

    private String state(UUID id) {
        return jdbc.queryForObject("SELECT STATE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?",
                String.class, id.toString());
    }

    private List<UnassignedDelivery> alerts(Instant now) {
        return unassigned.findAll(now).stream().filter(d -> d.deliveryId().equals(delivery)).toList();
    }

    private Transfer transfer(UUID driver) {
        var pending = transfers.findPending(driver);
        assertEquals(1, pending.size());
        return pending.get(0);
    }

    private void collect() {
        execute(delivery, assign(delivery),
                "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected");
    }

    private void interrupt(int version, Instant at) {
        var routeId = jdbc.queryForObject("SELECT ROUTE_ID FROM ROUTES WHERE DRIVER_ID = ?",
                String.class, omar.toString());
        handle(delivery, "DeliveryInterrupted", version, Map.of("driverId", omar, "routeId", routeId), at);
    }

    @Test
    void aParcelOnBoardWaitsForItsTransferToTheNewDriver() {
        collect();
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        assertEquals(Availability.OFFLINE, drivers.find(omar).orElseThrow().availability());
        assertTrue(incidents.holdsParcelsToTransfer(omar));

        interrupt(6, BREAKDOWN.plusSeconds(60));

        // Omar keeps the parcel and Sara has the meeting, then the drop-off, in her route.
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(omar).status());
        assertEquals(1, route(omar).parcelsOnBoard().size());
        var work = works.find(List.of(omar), MISSION.route().date()).get(omar);
        assertEquals(new CurrentWork.Activity(CurrentWork.ActivityStatus.INTERRUPTED,
                route(omar).reference(), 1, 2, null), work.activity());
        assertEquals(1, work.load().parcelCount());
        var incoming = mission(sara);
        assertEquals(MissionStatus.INCOMING, incoming.status());
        assertTrue(incoming.pickup().address().street().startsWith("Meeting point INC-"));
        assertEquals(0, HAY_RIAD.latitude().compareTo(incoming.pickup().address().latitude()));
        assertEquals(MISSION.destination().timeWindow(), incoming.destination().timeWindow());
        assertEquals(List.of(StopType.PICKUP, StopType.DROP_OFF),
                route(sara).stops().stream().map(s -> s.type()).toList());
        assertEquals(List.of(), route(sara).parcelsOnBoard());

        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.TRANSFER_OPENED,
                IncidentStepType.TRANSFER_ASSIGNED), timeline().stream().map(Incident.Step::type).toList());
        assertEquals(new Incident.StepDriver(sara, "Sara", "Test"), timeline().get(2).driver());
        assertEquals(delivery, timeline().get(2).deliveryId());
        verifyNoInteractions(publisher);
        assertEquals(List.of(), alerts(BREAKDOWN.plusSeconds(60)));

        // Both drivers know who comes and where. Nobody else sees the transfer.
        var given = transfer(omar);
        assertEquals(delivery, given.deliveryId());
        assertEquals(Transfer.Role.SENDER, given.role());
        assertEquals(Transfer.Status.AWAITING_HANDOVER, given.status());
        assertEquals(new Transfer.Party("Omar", "Test", route(omar).reference()), given.from());
        assertEquals(new Transfer.Party("Sara", "Test", route(sara).reference()), given.to());
        assertEquals(incoming.pickup().address(), given.meetingPoint());
        assertEquals(incoming.parcel(), given.parcel());
        assertEquals("Meeting point " + given.incidentReference(), given.meetingPoint().street());
        assertEquals(BREAKDOWN.plusSeconds(60), given.openedAt());
        assertEquals(new Transfer(given.deliveryId(), given.deliveryReference(), given.incidentReference(),
                Transfer.Role.RECEIVER, given.status(), given.from(), given.to(), given.meetingPoint(),
                given.parcel(), given.openedAt()), transfer(sara));
        assertEquals(List.of(), transfers.findPending(driver("Karim")));

        // Nothing starts before the transfer, and a new attempt changes nothing.
        assertThrows(StopNotNextException.class, () -> new StartPickupHandler(drivers, missions, routes,
                activity, missionEvents, transactions, Clock.fixed(BREAKDOWN, ZoneOffset.UTC))
                .handle(sara.toString(), delivery));
        retryAt(BREAKDOWN.plusSeconds(120));
        assertEquals(incoming, mission(sara));
    }

    @Test
    void anotherDriverReceivesTheParcelWhenTheReplacementBreaksDownToo() {
        collect();
        var sara = driver("Sara");
        breakDown(omar, null);
        interrupt(6, BREAKDOWN);
        // Without a position, the drivers meet at the last executed stop.
        assertEquals("Street", mission(sara).pickup().address().street());

        breakDown(sara, HAY_RIAD);
        var karim = driver("Karim");
        retryAt(BREAKDOWN.plusSeconds(60));

        assertEquals(MissionStatus.REASSIGNED, mission(sara).status());
        assertEquals(List.of(), route(sara).stops());
        assertEquals(MissionStatus.INCOMING, mission(karim).status());
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(omar).status());
        assertEquals("Karim", transfer(omar).to().firstName());
        assertEquals(Transfer.Role.RECEIVER, transfer(karim).role());
        assertEquals(List.of(), transfers.findPending(sara));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM TRANSFERS t JOIN MISSIONS f ON f.MISSION_ID = t.FROM_MISSION_ID
                JOIN MISSIONS m ON m.MISSION_ID = t.TO_MISSION_ID
                WHERE f.DRIVER_ID = ? AND m.DRIVER_ID = ?
                """, Integer.class, omar.toString(), karim.toString()));
    }

    @Test
    void theDeliveriesNotCollectedOnlyNeedAnotherDriver() {
        var assignment = assign(delivery);
        var planned = randomUUID();
        assign(planned);
        execute(delivery, assignment, "DeliveryPickupStarted");
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);

        interrupt(4, BREAKDOWN);
        retryAt(BREAKDOWN.plusSeconds(60));

        var route = ArgumentCaptor.forClass(UUID.class);
        for (UUID id : List.of(delivery, planned)) {
            verify(publisher).proposeReplacement(eq(id), anyInt(), any(), eq(omar),
                    eq(UUID.fromString(assignment.get("routeId").toString())), eq(sara), route.capture(), any());
            assertEquals("PROPOSED", state(id));
        }
        assertFalse(incidents.holdsParcelsToTransfer(omar));

        for (UUID id : List.of(delivery, planned)) {
            handle(id, "DeliveryReassigned", id.equals(delivery) ? 5 : 3, Map.of(
                    "previousDriverId", omar, "previousRouteId", assignment.get("routeId"),
                    "driverId", sara, "routeId", route.getValue()), BREAKDOWN.plusSeconds(90));
        }
        assertEquals(MissionStatus.REASSIGNED, mission(omar).status());
        assertEquals(List.of(), route(omar).stops());
        assertEquals(MissionStatus.ASSIGNED, mission(sara).status());
        assertEquals(4, route(sara).stops().size());
        assertEquals(List.of(IncidentStepType.REPORTED, IncidentStepType.REASSIGNED,
                IncidentStepType.REASSIGNED), timeline().stream().map(Incident.Step::type).toList());
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM TRANSFERS t JOIN MISSIONS m ON m.MISSION_ID = t.FROM_MISSION_ID
                WHERE m.DRIVER_ID = ?
                """, Integer.class, omar.toString()));
        assertEquals(Availability.OFFLINE, drivers.find(omar).orElseThrow().availability());
    }

    @Test
    void withoutAReplacementTheAdministrationIsAlertedAndTheSearchGoesOn() {
        collect();
        breakDown(omar, HAY_RIAD);
        interrupt(6, BREAKDOWN);

        assertEquals("PENDING", state(delivery));
        var alert = alerts(BREAKDOWN).get(0);
        assertEquals(BREAKDOWN, alert.waitingSince());
        // The pickup window is closed, but the search goes on until the end of the day.
        assertFalse(alert.pickupMissed());
        assertEquals(Transfer.Status.AWAITING_DRIVER, transfer(omar).status());
        assertNull(transfer(omar).to());
        assertNull(transfer(omar).meetingPoint());

        // Sara starts once the drop-off window is closed: a late arrival is accepted.
        var sara = driver("Sara");
        retryAt(MISSION.destination().timeWindow().endAt().plusSeconds(60));
        assertEquals(MissionStatus.INCOMING, mission(sara).status());
        assertEquals(List.of(), alerts(BREAKDOWN));
    }

    @Test
    void aCollectionKnownAfterTheProposalStillOpensATransfer() {
        execute(delivery, assign(delivery), "DeliveryPickupStarted", "DeliveryPickupReached");
        var sara = driver("Sara");
        breakDown(omar, HAY_RIAD);
        retryAt(BREAKDOWN);
        assertEquals("PROPOSED", state(delivery));

        var routeId = jdbc.queryForObject("SELECT ROUTE_ID FROM ROUTES WHERE DRIVER_ID = ?",
                String.class, omar.toString());
        handle(delivery, "DeliveryCollected", 5, Map.of("driverId", omar, "routeId", routeId), BREAKDOWN);
        interrupt(6, BREAKDOWN);

        assertEquals("ASSIGNED", state(delivery));
        assertEquals(MissionStatus.INCOMING, mission(sara).status());
        assertEquals(MissionStatus.ACKNOWLEDGED, mission(omar).status());
    }

    @Test
    void theDriverWhoBrokeDownIsNeverTheReplacement() {
        execute(delivery, assign(delivery), "DeliveryPickupStarted");
        breakDown(omar, HAY_RIAD);
        interrupt(4, BREAKDOWN);
        drivers.update(drivers.lock(omar).orElseThrow().startShift(BREAKDOWN));
        retryAt(BREAKDOWN.plusSeconds(60));
        assertEquals("PENDING", state(delivery));
        verifyNoInteractions(publisher);
    }
}

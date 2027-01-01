package com.logiflow.driver.integration.assignment;

import com.logiflow.driver.application.command.mission.StartDropOffHandler;
import com.logiflow.driver.application.command.mission.StartPickupHandler;
import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.exception.mission.MissionRemovedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.assignment.UnassignedDelivery;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.assignment.UnassignedDeliveryStore;
import com.logiflow.driver.domain.repository.mission.MissionStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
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
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Oracle through V12. No live dequeue/commit and no routing provider, one isolated depot, rolled back after every test.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
@Transactional
class AssignmentIT {
    @Autowired AssignmentStore assignments;
    @Autowired BreakdownStore breakdowns;
    @Autowired DriverSelection selection;
    @Autowired DriverStore drivers;
    @Autowired MissionStore missions;
    @Autowired RouteStore routes;
    @Autowired TransferStore transfers;
    @Autowired DepotStore depots;
    @Autowired DriverActivityHandler activity;
    @Autowired MissionEvents events;
    @Autowired JdbcTemplate jdbc;
    @Autowired UnassignedDeliveryStore unassigned;
    @Autowired TransactionOperations transactions;

    private static final Instant ROUTE_DAY = NOW.plus(Duration.ofDays(1));

    private final AssignmentPublisher publisher = mock(AssignmentPublisher.class);
    private final UUID delivery = randomUUID();
    private final UUID correlation = randomUUID();
    private final String city = "TEST" + delivery.toString().substring(0, 10);
    private final JsonMapper json = JsonMapper.builder().build();
    private DeliveryAssignmentHandler handler;

    @BeforeEach
    void setup() {
        jdbc.update("""
                INSERT INTO DEPOTS (CODE, NAME, CITY, LATITUDE, LONGITUDE)
                VALUES (?, 'Test depot', ?, 34.0209, -6.8416)
                """, city, city);
        handler = new DeliveryAssignmentHandler(assignments, proposer(NOW), activity, events,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private AssignmentProposer proposer(Instant now) {
        return new AssignmentProposer(assignments, selection, publisher, Clock.fixed(now, ZoneOffset.UTC));
    }

    private void retryAt(Instant now) {
        new AssignmentRetry(assignments, breakdowns, proposer(now), transactions,
                Clock.fixed(now, ZoneOffset.UTC)).retryAll();
    }

    private Optional<UnassignedDelivery> alertAt(Instant now) {
        return unassigned.findAll(now).stream().filter(d -> d.deliveryId().equals(delivery)).findFirst();
    }

    private UUID driver() {
        var id = randomUUID();
        var key = id.toString().substring(0, 13);
        drivers.insert(Driver.create(id, new Driver.Identity("Test", "Test",
                key + "@example.com", "+212600000003"), depots.find(city).orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", key), NOW));
        drivers.linkAccount(id, id.toString());
        drivers.activate(id.toString());
        drivers.update(drivers.lock(id).orElseThrow().startShift(NOW));
        return id;
    }

    private DeliveryEnvelope event(String type, int version, Object body) {
        return event(delivery, type, version, body);
    }

    private DeliveryEnvelope event(UUID id, String type, int version, Object body) {
        var envelope = new DeliveryEnvelope(randomUUID(), type, 1,
                new DeliveryEnvelope.Aggregate("Delivery", id, version),
                NOW.plusSeconds(version - 1L), correlation, json.valueToTree(body));
        return DeliveryEnvelope.parse(json.writeValueAsString(envelope));
    }

    private DeliveryEnvelope created() {
        return created(0.5);
    }

    // Two parcels of 300 kg never travel together, and their windows leave no time for two trips.
    private DeliveryEnvelope created(double weightKg) {
        var pickup = Map.of("address", Map.of("city", city, "street", "Street",
                        "countryCode", "MA", "latitude", 34.016, "longitude", -6.835),
                "timeWindow", MISSION.pickup().timeWindow());
        var parcel = Map.of("lengthCm", 32, "widthCm", 24, "heightCm", 2,
                "fragile", false, "weightKg", weightKg, "category", "DOCUMENTS");
        return event("DeliveryCreated", 1, Map.of("reference", MISSION.reference(),
                "pickup", pickup, "destination", MISSION.destination(), "parcel", parcel));
    }

    @Test
    void replayDoesNotProposeTwiceAndOnlyConfirmedWorkIsVisible() {
        var first = driver();
        var original = created();
        handler.handle(original);
        handler.handle(original);
        handler.handle(created());
        var route = ArgumentCaptor.forClass(UUID.class);
        verify(publisher, times(1)).propose(eq(delivery), eq(correlation), eq(first), route.capture(), eq(NOW));
        assertTrue(missions.find(first, delivery).isEmpty());
        var assignment = event("DeliveryAssigned", 2, Map.of("driverId", first, "routeId", route.getValue()));
        handler.handle(assignment);
        handler.handle(assignment);
        var row = missions.find(first, delivery).orElseThrow();
        assertEquals(MissionStatus.ASSIGNED, row.status());
        assertNull(row.removedAt());
        assertEquals(MISSION.reference(), row.reference());
        assertEquals(MISSION.route().date(), row.route().date());
        assertEquals(NOW.plusSeconds(1), row.assignedAt());
        assertTrue(row.route().reference().matches("RT-[0-9]{3,}"));
        assertEquals(0, new BigDecimal("0.001536").compareTo(jdbc.queryForObject(
                "SELECT PARCEL_VOLUME_M3 FROM MISSIONS WHERE DELIVERY_ID = ?",
                BigDecimal.class, delivery.toString())));
        assertTrue(missions.acknowledge(first, delivery, row.assignedAt()).isPresent());
        var second = driver();
        handler.handle(event("DeliveryReassigned", 3, Map.of(
                "previousDriverId", first, "previousRouteId", route.getValue(),
                "driverId", second, "routeId", randomUUID())));
        var replacement = missions.find(second, delivery).orElseThrow();
        assertEquals(MissionStatus.ASSIGNED, replacement.status());
        assertNull(replacement.removedAt());
        assertEquals(2, routes.find(second, replacement.route().reference()).orElseThrow().stops().size());
        handler.handle(event("DeliveryCancelled", 4, Map.of("reason", "OTHER")));
        handler.handle(original);
        var old = missions.find(first, delivery).orElseThrow();
        assertEquals(MissionStatus.REASSIGNED, old.status());
        assertEquals(row.assignedAt(), old.acknowledgedAt());
        assertEquals(NOW.plusSeconds(2), old.removedAt());
        assertEquals(List.of(), routes.find(first, old.route().reference()).orElseThrow().stops());
        var removed = missions.find(second, delivery).orElseThrow();
        assertEquals(List.of(), routes.find(second, removed.route().reference()).orElseThrow().stops());
        assertEquals(MissionStatus.CANCELLED, removed.status());
        assertEquals(NOW.plusSeconds(3), removed.removedAt());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM MISSIONS WHERE DELIVERY_ID = ?",
                Integer.class, delivery.toString()));
        verifyNoMoreInteractions(publisher);
    }

    @Test
    void confirmedMissionBlocksItsSlotUntilCancellation() {
        var driver = driver();
        handler.handle(created(300));
        var route = ArgumentCaptor.forClass(UUID.class);
        verify(publisher).propose(eq(delivery), eq(correlation), eq(driver), route.capture(), eq(NOW));
        handler.handle(event("DeliveryAssigned", 2, Map.of("driverId", driver, "routeId", route.getValue())));
        assertTrue(missions.acknowledge(driver, delivery, NOW.plusSeconds(1)).isPresent());
        assertEquals(MissionStatus.ACKNOWLEDGED, missions.find(driver, delivery).orElseThrow().status());

        var other = randomUUID();
        handler.handle(new DeliveryEnvelope(randomUUID(), "DeliveryCreated", 1,
                new DeliveryEnvelope.Aggregate("Delivery", other, 1), NOW, randomUUID(), created(300).payload()));
        verifyNoMoreInteractions(publisher);

        handler.handle(event("DeliveryCancelled", 3, Map.of("reason", "OTHER")));
        var next = randomUUID();
        handler.handle(new DeliveryEnvelope(randomUUID(), "DeliveryCreated", 1,
                new DeliveryEnvelope.Aggregate("Delivery", next, 1), NOW, randomUUID(), created(300).payload()));
        verify(publisher).propose(eq(next), any(), eq(driver), eq(route.getValue()), eq(NOW));
        var cancelled = missions.find(driver, delivery).orElseThrow();
        assertEquals(MissionStatus.CANCELLED, cancelled.status());
        assertEquals(NOW.plusSeconds(1), cancelled.acknowledgedAt());
        assertEquals(NOW.plusSeconds(2), cancelled.removedAt());
    }

    @Test
    void routeFollowsItsMissionsAndKeepsRemovedOnesOut() {
        var driver = driver();
        var later = randomUUID();
        assign(later, driver, Duration.ofHours(3));
        var reference = missions.find(driver, later).orElseThrow().route().reference();
        var first = routes.find(driver, reference).orElseThrow();
        assertEquals(MISSION.route().date(), first.date());
        assertEquals(List.of(later, later), first.stops().stream().map(s -> s.deliveryId()).toList());

        assign(delivery, driver, Duration.ZERO);
        var both = routes.findCurrent(driver, MISSION.route().date()).orElseThrow();
        assertEquals(reference, both.reference());
        assertTrue(both.version() > first.version());
        assertEquals(List.of(1, 2, 3, 4), both.stops().stream().map(s -> s.rank()).toList());
        assertEquals(List.of(delivery, delivery, later, later),
                both.stops().stream().map(s -> s.deliveryId()).toList());
        assertEquals(List.of(StopType.PICKUP, StopType.DROP_OFF, StopType.PICKUP, StopType.DROP_OFF),
                both.stops().stream().map(s -> s.type()).toList());
        // Depot to pickup, then pickup to drop-off and back for the second parcel.
        assertDistances(both, "1.06", "4.62", "4.62", "4.62");

        handler.handle(event("DeliveryCancelled", 3, Map.of("reason", "OTHER")));
        var after = routes.find(driver, reference).orElseThrow();
        assertTrue(after.version() > both.version());
        assertEquals(List.of(1, 2), after.stops().stream().map(s -> s.rank()).toList());
        assertEquals(List.of(later, later), after.stops().stream().map(s -> s.deliveryId()).toList());
        assertDistances(after, "1.06", "4.62");
        assertEquals(MissionStatus.CANCELLED, missions.find(driver, delivery).orElseThrow().status());
    }

    @Test
    void parcelsOfTheSameTripShareTheRouteWithArrivalTimes() {
        var driver = driver();
        assign(delivery, driver, Duration.ZERO);
        var other = randomUUID();
        assign(other, driver, Duration.ZERO);
        var route = routes.findCurrent(driver, MISSION.route().date()).orElseThrow();
        assertEquals(List.of(StopType.PICKUP, StopType.PICKUP, StopType.DROP_OFF, StopType.DROP_OFF),
                route.stops().stream().map(s -> s.type()).toList());
        assertDistances(route, "1.06", "0.00", "4.62", "0.00");
        // The driver is expected when each window opens, then after five minutes of service.
        var pickup = MISSION.pickup().timeWindow().startAt();
        var dropOff = MISSION.destination().timeWindow().startAt();
        assertEquals(List.of(pickup, pickup.plusSeconds(300), dropOff, dropOff.plusSeconds(300)),
                route.stops().stream().map(s -> s.estimatedArrivalAt()).toList());
    }

    @Test
    void aStartedPickupStaysFirstWhenAnEarlierDeliveryArrives() {
        var driver = driver();
        assign(delivery, driver, Duration.ofHours(3));
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        var routeId = jdbc.queryForObject("SELECT ROUTE_ID FROM ROUTES WHERE ROUTE_REFERENCE = ?",
                String.class, reference);
        var started = Map.of("driverId", driver, "routeId", routeId);
        assertThrows(IllegalStateException.class, () -> handler.handle(event("DeliveryPickupStarted", 3,
                Map.of("driverId", randomUUID(), "routeId", routeId))));
        handler.handle(event("DeliveryPickupStarted", 3, started));

        var earlier = confirmEarlier(driver, routeId);
        var stops = routes.find(driver, reference).orElseThrow().stops();
        assertEquals(delivery, stops.get(0).deliveryId());
        assertEquals(StopType.PICKUP, stops.get(0).type());
        assertEquals(4, stops.size());
    }

    // Assigned to the driver although its window will be missed: the selection would refuse it.
    private UUID confirmEarlier(UUID driver, String routeId) {
        var earlier = randomUUID();
        assignments.lock(earlier);
        assignments.remember(earlier, correlation, new DeliveryJob(MISSION.reference(), MISSION.pickup(),
                MISSION.destination(), new DeliveryJob.Load("DOCUMENTS", BigDecimal.ONE, false, BigDecimal.ONE)), NOW);
        assignments.confirm(earlier, driver, UUID.fromString(routeId), NOW);
        return earlier;
    }

    private void leave(UUID driver, UUID id) {
        new StartPickupHandler(drivers, missions, routes, transfers, activity, events, transactions,
                Clock.fixed(ROUTE_DAY, ZoneOffset.UTC)).handle(driver.toString(), id);
    }

    private Availability availability(UUID driver) {
        return drivers.find(driver).orElseThrow().availability();
    }

    @Test
    void aRequestedPickupKeepsItsPlaceUntilTheDepartureIsConfirmed() {
        var driver = driver();
        assign(delivery, driver, Duration.ofHours(3));
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        missions.acknowledge(driver, delivery, NOW);
        leave(driver, delivery);
        var requested = missions.find(driver, delivery).orElseThrow();
        assertEquals(ROUTE_DAY, requested.pickupRequestedAt());
        assertNull(requested.pickupStartedAt());
        assertEquals(Availability.BUSY, availability(driver));

        var routeId = jdbc.queryForObject("SELECT ROUTE_ID FROM ROUTES WHERE ROUTE_REFERENCE = ?",
                String.class, reference);
        var earlier = confirmEarlier(driver, routeId);
        missions.acknowledge(driver, earlier, NOW);
        assertEquals(delivery, routes.find(driver, reference).orElseThrow().stops().get(0).deliveryId());
        assertThrows(StopNotNextException.class, () -> leave(driver, earlier));

        handler.handle(event("DeliveryPickupStarted", 3, Map.of("driverId", driver, "routeId", routeId)));
        assertEquals(NOW.plusSeconds(2), missions.find(driver, delivery).orElseThrow().pickupStartedAt());
        assertNull(missions.find(driver, earlier).orElseThrow().pickupRequestedAt());
        assertNull(missions.find(driver, delivery).orElseThrow().pickupReachedAt());

        assertThrows(IllegalStateException.class, () -> handler.handle(event("DeliveryPickupReached", 4,
                Map.of("driverId", randomUUID(), "routeId", routeId))));
        handler.handle(event("DeliveryPickupReached", 4, Map.of("driverId", driver, "routeId", routeId)));
        assertEquals(NOW.plusSeconds(3), missions.find(driver, delivery).orElseThrow().pickupReachedAt());
    }

    @Test
    void aCollectionLoadsTheParcelAndOpensTheNextStop() {
        var driver = driver();
        assign(delivery, driver, Duration.ZERO);
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        var routeId = jdbc.queryForObject("SELECT ROUTE_ID FROM ROUTES WHERE ROUTE_REFERENCE = ?",
                String.class, reference);
        missions.acknowledge(driver, delivery, NOW);
        leave(driver, delivery);
        var assignment = Map.of("driverId", driver, "routeId", routeId);
        handler.handle(event("DeliveryPickupStarted", 3, assignment));
        handler.handle(event("DeliveryPickupReached", 4, assignment));
        var before = routes.find(driver, reference).orElseThrow();
        assertEquals(List.of(), before.parcelsOnBoard());

        var collected = event("DeliveryCollected", 5, assignment);
        handler.handle(collected);
        handler.handle(collected);

        var after = routes.find(driver, reference).orElseThrow();
        assertEquals(before.version() + 1, after.version());
        assertEquals(1, after.completedStops());
        assertEquals(NOW.plusSeconds(4), after.stops().get(0).completedAt());
        assertEquals(List.of(delivery), after.parcelsOnBoard().stream().map(s -> s.deliveryId()).toList());
        assertEquals(StopType.DROP_OFF, after.nextStop().orElseThrow().type());
        assertEquals(Availability.BUSY, availability(driver));
    }

    @Test
    void theNextDropOffKeepsItsPlaceOnceTheDriverLeaves() {
        var driver = driver();
        assign(delivery, driver, Duration.ofHours(3));
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        var routeId = jdbc.queryForObject("SELECT ROUTE_ID FROM ROUTES WHERE ROUTE_REFERENCE = ?",
                String.class, reference);
        var assignment = Map.of("driverId", driver, "routeId", routeId);
        var startDropOff = new StartDropOffHandler(drivers, missions, routes, transfers, activity, events,
                transactions, Clock.fixed(ROUTE_DAY, ZoneOffset.UTC));
        missions.acknowledge(driver, delivery, NOW);
        leave(driver, delivery);
        handler.handle(event("DeliveryPickupStarted", 3, assignment));
        handler.handle(event("DeliveryPickupReached", 4, assignment));
        assertThrows(StopNotNextException.class, () -> startDropOff.handle(driver.toString(), delivery));
        handler.handle(event("DeliveryCollected", 5, assignment));

        var requested = startDropOff.handle(driver.toString(), delivery);
        assertEquals(ROUTE_DAY, requested.dropOffRequestedAt());
        assertNull(requested.dropOffStartedAt());
        assertEquals(requested, startDropOff.handle(driver.toString(), delivery));

        // A delivery assigned meanwhile comes after the drop-off, whatever its windows.
        var earlier = confirmEarlier(driver, routeId);
        var route = routes.find(driver, reference).orElseThrow();
        assertEquals(List.of(delivery, delivery, earlier, earlier),
                route.stops().stream().map(s -> s.deliveryId()).toList());

        assertThrows(IllegalStateException.class, () -> handler.handle(event("DeliveryDropOffStarted", 6,
                Map.of("driverId", randomUUID(), "routeId", routeId))));
        handler.handle(event("DeliveryDropOffStarted", 6, assignment));
        handler.handle(event("DeliveryDropOffReached", 7, assignment));
        var reached = missions.find(driver, delivery).orElseThrow();
        assertEquals(NOW.plusSeconds(5), reached.dropOffStartedAt());
        assertEquals(NOW.plusSeconds(6), reached.dropOffReachedAt());
        handler.handle(event("DeliveryRecipientVerified", 8, assignment));
        assertEquals(reached, missions.find(driver, delivery).orElseThrow());
        // The parcel stays on board until the handover.
        assertEquals(1, routes.find(driver, reference).orElseThrow().parcelsOnBoard().size());
    }

    @Test
    void aCancellationSavedFirstReleasesTheDriver() {
        var driver = driver();
        assign(delivery, driver, Duration.ZERO);
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        missions.acknowledge(driver, delivery, NOW);
        leave(driver, delivery);
        handler.handle(event("DeliveryCancelled", 3, Map.of("reason", "OTHER")));
        var removed = missions.find(driver, delivery).orElseThrow();
        assertEquals(MissionStatus.CANCELLED, removed.status());
        assertNull(removed.pickupStartedAt());
        assertEquals(List.of(), routes.find(driver, reference).orElseThrow().stops());
        assertEquals(Availability.AVAILABLE, availability(driver));
        assertThrows(MissionRemovedException.class, () -> leave(driver, delivery));
    }

    @Test
    void theHandoverUnloadsTheParcelAndTheLastOneEndsTheRoute() {
        var driver = driver();
        assign(delivery, driver, Duration.ZERO);
        var last = randomUUID();
        assign(last, driver, Duration.ofHours(3));
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        var assignment = assignment(driver, reference);

        executeUntilTheVerification(driver, delivery, assignment);
        var before = routes.find(driver, reference).orElseThrow();
        assertThrows(IllegalStateException.class, () -> handler.handle(event("DeliveryCompleted", 9,
                Map.of("driverId", randomUUID(), "routeId", assignment.get("routeId")))));
        var completed = event("DeliveryCompleted", 9, assignment);
        handler.handle(completed);
        handler.handle(completed);

        var mission = missions.find(driver, delivery).orElseThrow();
        assertEquals(MissionStatus.COMPLETED, mission.status());
        assertEquals(NOW.plusSeconds(8), mission.completedAt());
        assertNull(mission.removedAt());
        var route = routes.find(driver, reference).orElseThrow();
        assertEquals(before.version() + 1, route.version());
        assertEquals(2, route.completedStops());
        assertEquals(NOW.plusSeconds(8), route.stops().get(1).completedAt());
        assertEquals(List.of(), route.parcelsOnBoard());
        assertTrue(route.nextIsPickupOf(last));
        assertEquals(Availability.BUSY, availability(driver));
        // Readable on its route day only, then by its identifier.
        assertEquals(2, missions.findCurrent(driver, MISSION.route().date()).size());
        assertEquals(List.of(last), missions.findCurrent(driver, MISSION.route().date().plusDays(1))
                .stream().map(m -> m.deliveryId()).toList());

        executeUntilTheVerification(driver, last, assignment);
        handler.handle(event(last, "DeliveryCompleted", 9, assignment));
        assertEquals(Availability.AVAILABLE, availability(driver));
        assertTrue(routes.findCurrent(driver, MISSION.route().date()).isEmpty());

        // A delivery assigned later the same day starts the route again.
        var added = confirmEarlier(driver, assignment.get("routeId").toString());
        missions.acknowledge(driver, added, NOW);
        leave(driver, added);
        assertEquals(Availability.BUSY, availability(driver));
    }

    private Map<String, Object> assignment(UUID driver, String reference) {
        return Map.of("driverId", driver, "routeId", jdbc.queryForObject(
                "SELECT ROUTE_ID FROM ROUTES WHERE ROUTE_REFERENCE = ?", String.class, reference));
    }

    private void executeUntilTheVerification(UUID driver, UUID id, Map<String, Object> assignment) {
        missions.acknowledge(driver, id, NOW);
        leave(driver, id);
        handler.handle(event(id, "DeliveryPickupStarted", 3, assignment));
        handler.handle(event(id, "DeliveryPickupReached", 4, assignment));
        handler.handle(event(id, "DeliveryCollected", 5, assignment));
        new StartDropOffHandler(drivers, missions, routes, transfers, activity, events, transactions,
                Clock.fixed(ROUTE_DAY, ZoneOffset.UTC)).handle(driver.toString(), id);
        handler.handle(event(id, "DeliveryDropOffStarted", 6, assignment));
        handler.handle(event(id, "DeliveryDropOffReached", 7, assignment));
        handler.handle(event(id, "DeliveryRecipientVerified", 8, assignment));
    }

    @Test
    void aCancellationEndsAStartedRouteOnlyWithoutOtherStops() {
        var driver = driver();
        assign(delivery, driver, Duration.ofHours(3));
        var started = randomUUID();
        assign(started, driver, Duration.ZERO);
        var last = randomUUID();
        assign(last, driver, Duration.ofHours(6));
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        jdbc.update("UPDATE ROUTE_STOPS SET COMPLETED_AT = ? WHERE ROUTE_REFERENCE = ? AND STOP_RANK < 3",
                NOW.atOffset(ZoneOffset.UTC), reference);
        missions.acknowledge(driver, delivery, NOW);
        leave(driver, delivery);
        handler.handle(event("DeliveryCancelled", 3, Map.of("reason", "OTHER")));
        assertEquals(Availability.BUSY, availability(driver));
        handler.handle(event(last, "DeliveryCancelled", 3, Map.of("reason", "OTHER")));
        assertEquals(Availability.AVAILABLE, availability(driver));
    }

    @Test
    void completedStopsKeepTheirPlaceWhenTheRouteChanges() {
        var driver = driver();
        assign(delivery, driver, Duration.ZERO);
        var reference = missions.find(driver, delivery).orElseThrow().route().reference();
        jdbc.update("UPDATE ROUTE_STOPS SET COMPLETED_AT = ? WHERE ROUTE_REFERENCE = ? AND STOP_RANK = 1",
                NOW.atOffset(ZoneOffset.UTC), reference);
        var later = randomUUID();
        assign(later, driver, Duration.ofHours(3));
        var stops = routes.find(driver, reference).orElseThrow().stops();
        assertEquals(List.of(delivery, delivery, later, later),
                stops.stream().map(s -> s.deliveryId()).toList());
        assertEquals(NOW, stops.get(0).completedAt());
        assertNull(stops.get(1).completedAt());
        assertEquals(List.of(1, 2, 3, 4), stops.stream().map(s -> s.rank()).toList());
    }

    private void assign(UUID id, UUID driver, Duration shift) {
        var body = json.convertValue(created().payload(), Map.class);
        for (String stop : List.of("pickup", "destination")) {
            var window = stop.equals("pickup")
                    ? MISSION.pickup().timeWindow() : MISSION.destination().timeWindow();
            ((Map<String, Object>) body.get(stop)).put("timeWindow", Map.of(
                    "startAt", window.startAt().plus(shift), "endAt", window.endAt().plus(shift)));
        }
        clearInvocations(publisher);
        handler.handle(event(id, "DeliveryCreated", 1, body));
        var route = ArgumentCaptor.forClass(UUID.class);
        verify(publisher).propose(eq(id), any(), eq(driver), route.capture(), eq(NOW));
        handler.handle(event(id, "DeliveryAssigned", 2, Map.of("driverId", driver, "routeId", route.getValue())));
    }

    private static void assertDistances(Route route, String... expected) {
        assertEquals(List.of(expected), route.stops().stream()
                .map(s -> s.distanceKm().setScale(2).toPlainString()).toList());
    }

    @Test
    void lateCreationCannotResurrectACancellation() {
        driver();
        handler.handle(event("DeliveryCancelled", 2, Map.of("reason", "OTHER")));
        handler.handle(created());
        verifyNoInteractions(publisher);
        assertEquals("CANCELLED", state());
    }

    @Test
    void noCandidateLeavesTheJobPending() {
        handler.handle(created());
        assertEquals("PENDING", state());
        verifyNoInteractions(publisher);
    }

    @Test
    void aWaitingDeliveryIsProposedOnceADriverStartsAShift() {
        handler.handle(created());
        assertEquals(new UnassignedDelivery(delivery, MISSION.reference(), city,
                MISSION.pickup().timeWindow(), NOW, false), alertAt(NOW).orElseThrow());
        retryAt(NOW.plusSeconds(60));
        assertEquals("PENDING", state());

        var driver = driver();
        var later = NOW.plusSeconds(120);
        retryAt(later);
        retryAt(later.plusSeconds(60));
        verify(publisher, times(1)).propose(eq(delivery), eq(correlation), eq(driver), any(), eq(later));
        assertEquals("PROPOSED", state());
        // A proposal without an answer becomes an alert again.
        assertTrue(alertAt(later).isEmpty());
        assertTrue(alertAt(NOW.plusSeconds(301)).isPresent());
    }

    @Test
    void theSystemStopsTryingWhenThePickupWindowCloses() {
        handler.handle(created());
        driver();
        var closed = MISSION.pickup().timeWindow().endAt();
        retryAt(closed);
        verifyNoInteractions(publisher);
        assertTrue(alertAt(closed).orElseThrow().pickupMissed());
        assertTrue(alertAt(closed.plus(Duration.ofDays(7))).isEmpty());
        handler.handle(event("DeliveryCancelled", 2, Map.of("reason", "OTHER")));
        assertTrue(alertAt(closed).isEmpty());
    }

    // V9 fills the new column of the older requests with this expression.
    @Test
    void theMigrationReadsTheSamePickupEnd() {
        handler.handle(created());
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ? AND PICKUP_END_AT =
                    JSON_VALUE(JOB, '$.pickup.timeWindow.endAt' RETURNING TIMESTAMP WITH TIME ZONE)
                """, Integer.class, delivery.toString()));
    }

    @Test
    void anotherDeliveryCannotReuseAReservedSlot() {
        driver();
        handler.handle(created(300));
        var other = randomUUID();
        handler.handle(new DeliveryEnvelope(randomUUID(), "DeliveryCreated", 1,
                new DeliveryEnvelope.Aggregate("Delivery", other, 1), NOW, randomUUID(), created(300).payload()));
        verify(publisher, times(1)).propose(any(), any(), any(), any(), any());
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT STATE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?", String.class, other.toString()));
    }

    private String state() {
        return jdbc.queryForObject("SELECT STATE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?",
                String.class, delivery.toString());
    }
}

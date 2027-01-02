package com.logiflow.delivery.infrastructure.messaging.assignment;

import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CollectParcel;
import com.logiflow.delivery.domain.command.FailAttempt;
import com.logiflow.delivery.domain.command.InterruptDelivery;
import com.logiflow.delivery.domain.command.ReachDropOff;
import com.logiflow.delivery.domain.command.ReachPickup;
import com.logiflow.delivery.domain.command.ReachReturn;
import com.logiflow.delivery.domain.command.StartDropOff;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.command.StartReturn;
import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryInterrupted;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.event.DeliveryReturnRequired;
import com.logiflow.delivery.domain.event.DeliveryReturnStarted;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.DriverContact;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DriverContactStore;
import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssignmentProposalHandlerTest {
    private final UUID id = randomUUID();
    private final UUID driver = randomUUID();
    private final UUID route = randomUUID();
    private final UUID correlation = randomUUID();
    private final Instant now = Instant.parse("2027-01-10T13:00:00Z");
    private final Delivery requested = Delivery.from(Delivery.create(
            createCommand(correlation, "client", PICKUP, DESTINATION, PARCEL),
            id, REFERENCE, PRICE, randomUUID(), now.minusSeconds(10)));
    private final DeliveryEventStore store = mock(DeliveryEventStore.class);
    private final DriverContactStore contacts = mock(DriverContactStore.class);
    private final AssignmentProposalHandler handler = new AssignmentProposalHandler(
            store, contacts, Clock.fixed(now, ZoneOffset.UTC));

    private MessageEnvelope proposal(int schema) {
        return new MessageEnvelope(randomUUID(), "DeliveryAssignmentProposed", schema,
                new MessageEnvelope.Aggregate("Delivery", id, 1), now, correlation,
                JsonMapper.builder().build().valueToTree(Map.of("driverId", driver, "routeId", route)));
    }

    @Test
    void onlyTheFirstProposalAdvancesTheAggregate() {
        when(store.load(id)).thenReturn(Optional.of(requested));
        handler.handle(proposal(1));
        var captured = ArgumentCaptor.forClass(DeliveryAssigned.class);
        verify(store).append(captured.capture());
        var event = captured.getValue();
        assertEquals(driver, event.assignment().driverId());
        assertEquals(route, event.assignment().routeId());
        assertEquals(correlation, event.metadata().commandId());
        assertEquals(2, event.metadata().aggregateVersion());
        when(store.load(id)).thenReturn(Optional.of(requested.apply(event)));
        handler.handle(proposal(1));
        verify(store, times(1)).append(any());
    }

    @Test
    void cancellationBeforeTheProposalWins() {
        var cancelled = requested.apply(requested.cancel(
                new CancelDelivery(randomUUID(), id, "client", 1, CANCELLATION), randomUUID(), now));
        when(store.load(id)).thenReturn(Optional.of(cancelled));
        handler.handle(proposal(1));
        verify(store, never()).append(any());
    }

    @Test
    void acknowledgementIsConsumedWithoutAdvancingTheDelivery() {
        var payload = JsonMapper.builder().build().valueToTree(Map.of(
                "driverId", driver, "deliveryId", id, "acknowledgedAt", now.toString()));
        var mission = new MessageEnvelope.Aggregate("Mission", randomUUID(), 2);
        handler.handle(new MessageEnvelope(randomUUID(), "DeliveryAcknowledged", 1,
                mission, now, correlation, payload));
        assertThrows(IllegalArgumentException.class, () -> handler.handle(new MessageEnvelope(
                randomUUID(), "DeliveryAcknowledged", 1, mission, now.plusSeconds(1), correlation, payload)));
        verifyNoInteractions(store);
    }

    private Delivery scheduled(UUID assignedDriver) {
        return requested.apply(requested.assign(new AssignDelivery(randomUUID(), id, 1,
                new DeliveryAssignment(assignedDriver, route)), randomUUID(), now));
    }

    private MessageEnvelope departure(int version) {
        return departure("DeliveryPickupRequested", version);
    }

    private MessageEnvelope departure(String type, int version) {
        return new MessageEnvelope(randomUUID(), type, 1,
                new MessageEnvelope.Aggregate("Mission", randomUUID(), version), now, correlation,
                JsonMapper.builder().build().valueToTree(Map.of(
                        "deliveryId", id, "driverId", driver, "routeId", route)));
    }

    // The two messages for the Notification Service.
    @Test
    void thePlannedTransfersAndMissingReplacementsNeverChangeTheDelivery() {
        for (String type : List.of("DeliveryTransferPlanned", "DeliveryReplacementNotFound")) {
            handler.handle(new MessageEnvelope(randomUUID(), type, 1,
                    new MessageEnvelope.Aggregate("Delivery", id, 6), now, correlation,
                    JsonMapper.builder().build().valueToTree(Map.of("driverId", driver, "routeId", route))));
            var incomplete = new MessageEnvelope(randomUUID(), type, 1,
                    new MessageEnvelope.Aggregate("Delivery", id, 6), now, correlation,
                    JsonMapper.builder().build().valueToTree(Map.of("driverId", driver)));
            assertThrows(IllegalArgumentException.class, () -> handler.handle(incomplete));
        }
        verifyNoInteractions(store);
    }

    @Test
    void aRequestedDepartureStartsThePickupOnce() {
        var scheduled = scheduled(driver);
        when(store.load(id)).thenReturn(Optional.of(scheduled));
        handler.handle(departure(3));
        var captured = ArgumentCaptor.forClass(DeliveryPickupStarted.class);
        verify(store).append(captured.capture());
        var event = captured.getValue();
        assertEquals(new DeliveryAssignment(driver, route), event.assignment());
        assertEquals(correlation, event.metadata().commandId());
        assertEquals(driver.toString(), event.metadata().actorId());
        assertEquals(now, event.metadata().occurredAt());

        var started = scheduled.apply(event);
        assertEquals(DeliveryStatus.PICKING_UP, started.status());
        when(store.load(id)).thenReturn(Optional.of(started));
        handler.handle(departure(3));
        verify(store, times(1)).append(any());
    }

    @Test
    void aDepartureAfterACancellationOrAReassignmentIsRefused() {
        var scheduled = scheduled(driver);
        when(store.load(id)).thenReturn(Optional.of(scheduled.apply(scheduled.cancel(
                new CancelDelivery(randomUUID(), id, "client", 2, CANCELLATION), randomUUID(), now))));
        handler.handle(departure(3));

        when(store.load(id)).thenReturn(Optional.of(scheduled(randomUUID())));
        handler.handle(departure(3));
        verify(store, never()).append(any());
    }

    @Test
    void anInvalidDepartureIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> handler.handle(departure(2)));
        when(store.load(id)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> handler.handle(departure(3)));
        verify(store, never()).append(any());
    }

    @Test
    void aRequestedDropOffStartsOnceTheParcelIsCollected() {
        var request = departure("DeliveryDropOffRequested", 4);
        var assignment = new DeliveryAssignment(driver, route);
        var scheduled = scheduled(driver);
        var started = scheduled.apply(scheduled.startPickup(
                new StartPickup(randomUUID(), id, 2, assignment), randomUUID(), now));
        var reached = started.apply(started.reachPickup(
                new ReachPickup(randomUUID(), id, 3, driver), randomUUID(), now));
        when(store.load(id)).thenReturn(Optional.of(reached));
        handler.handle(request);
        verify(store, never()).append(any());

        var collected = reached.apply(reached.collect(
                new CollectParcel(randomUUID(), id, 4, driver), randomUUID(), now));
        when(store.load(id)).thenReturn(Optional.of(collected));
        handler.handle(request);
        var captured = ArgumentCaptor.forClass(DeliveryDropOffStarted.class);
        verify(store).append(captured.capture());
        assertEquals(assignment, captured.getValue().assignment());
        assertEquals(correlation, captured.getValue().metadata().commandId());

        var left = collected.apply(captured.getValue());
        assertEquals(DeliveryStatus.IN_TRANSIT, left.status());
        when(store.load(id)).thenReturn(Optional.of(left));
        handler.handle(request);
        verify(store, times(1)).append(any());
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(departure("DeliveryDropOffRequested", 3)));
    }

    private MessageEnvelope incident(int version, Object deliveries) {
        return incident("VEHICLE_BREAKDOWN", version, deliveries);
    }

    private MessageEnvelope incident(String reason, int version, Object deliveries) {
        return new MessageEnvelope(randomUUID(), "IncidentReported", 1,
                new MessageEnvelope.Aggregate("Incident", randomUUID(), version), now, correlation,
                JsonMapper.builder().build().valueToTree(Map.of("reference", "INC-014",
                        "scope", "ROUTE", "reason", reason,
                        "driverId", driver, "routeId", route, "deliveries", deliveries)));
    }

    private Delivery started(UUID assignedDriver) {
        var scheduled = scheduled(assignedDriver);
        return scheduled.apply(scheduled.startPickup(new StartPickup(randomUUID(), id, 2,
                new DeliveryAssignment(assignedDriver, route)), randomUUID(), now));
    }

    private MessageEnvelope breakdown() {
        return incident(1, List.of(Map.of("deliveryId", id, "parcelOnBoard", false)));
    }

    @Test
    void aBreakdownInterruptsTheDeliveriesInProgressOnce() {
        var started = started(driver);
        when(store.load(id)).thenReturn(Optional.of(started));
        handler.handle(breakdown());
        var captured = ArgumentCaptor.forClass(DeliveryInterrupted.class);
        verify(store).append(captured.capture());
        assertEquals(new DeliveryAssignment(driver, route), captured.getValue().assignment());
        assertEquals(correlation, captured.getValue().metadata().commandId());

        when(store.load(id)).thenReturn(Optional.of(started.apply(captured.getValue())));
        handler.handle(breakdown());
        // Not started, or already given to another driver.
        when(store.load(id)).thenReturn(Optional.of(scheduled(driver)));
        handler.handle(breakdown());
        when(store.load(id)).thenReturn(Optional.of(started(randomUUID())));
        handler.handle(breakdown());
        verify(store, times(1)).append(any());
    }

    private MessageEnvelope replacement(UUID previous, UUID next, int version) {
        return new MessageEnvelope(randomUUID(), "DeliveryReassignmentProposed", 1,
                new MessageEnvelope.Aggregate("Delivery", id, version), now, correlation,
                JsonMapper.builder().build().valueToTree(Map.of("previousDriverId", previous,
                        "previousRouteId", route, "driverId", next, "routeId", randomUUID())));
    }

    @Test
    void aReplacementIsAcceptedUntilTheCollection() {
        var next = randomUUID();
        for (var delivery : List.of(scheduled(driver), started(driver))) {
            clearInvocations(store);
            when(store.load(id)).thenReturn(Optional.of(delivery));
            handler.handle(replacement(driver, next, 2));
            var captured = ArgumentCaptor.forClass(DeliveryReassigned.class);
            verify(store).append(captured.capture());
            assertEquals(next, captured.getValue().assignment().driverId());
            assertEquals(delivery.status(), delivery.apply(captured.getValue()).status());

            when(store.load(id)).thenReturn(Optional.of(delivery.apply(captured.getValue())));
            handler.handle(replacement(driver, randomUUID(), 2));
            verify(store, times(1)).append(any());
        }

        clearInvocations(store);
        var reached = started(driver).apply(started(driver).reachPickup(
                new ReachPickup(randomUUID(), id, 3, driver), randomUUID(), now));
        when(store.load(id)).thenReturn(Optional.of(reached.apply(reached.collect(
                new CollectParcel(randomUUID(), id, 4, driver), randomUUID(), now))));
        handler.handle(replacement(driver, next, 2));
        verify(store, never()).append(any());
        assertThrows(IllegalArgumentException.class, () -> handler.handle(replacement(driver, next, 1)));
        assertThrows(IllegalArgumentException.class, () -> handler.handle(replacement(driver, driver, 2)));
    }

    private MessageEnvelope transfer(UUID receiver, int version, String arrival) {
        return new MessageEnvelope(randomUUID(), "DeliveryTransferConfirmed", 1,
                new MessageEnvelope.Aggregate("Mission", randomUUID(), version), now, correlation,
                JsonMapper.builder().build().valueToTree(Map.of("deliveryId", id, "previousDriverId", driver,
                        "previousRouteId", route, "driverId", receiver, "routeId", randomUUID(),
                        "estimatedArrivalAt", arrival)));
    }

    @Test
    void aConfirmedTransferResumesTheInterruptedTransportOnce() {
        var receiver = randomUUID();
        var arrival = "2027-01-10T13:38:00Z";
        var reached = started(driver).apply(started(driver).reachPickup(
                new ReachPickup(randomUUID(), id, 3, driver), randomUUID(), now));
        var collected = reached.apply(reached.collect(
                new CollectParcel(randomUUID(), id, 4, driver), randomUUID(), now));
        when(store.load(id)).thenReturn(Optional.of(collected));
        handler.handle(transfer(receiver, 3, arrival));
        verify(store, never()).append(any());

        var interrupted = collected.apply(collected.interrupt(new InterruptDelivery(randomUUID(), id, 5,
                new DeliveryAssignment(driver, route)), randomUUID(), now));
        when(store.load(id)).thenReturn(Optional.of(interrupted));
        handler.handle(transfer(receiver, 3, arrival));
        var captured = ArgumentCaptor.forClass(DeliveryResumed.class);
        verify(store).append(captured.capture());
        assertEquals(receiver, captured.getValue().assignment().driverId());
        assertEquals(Instant.parse(arrival), captured.getValue().estimatedArrivalAt());
        assertEquals(correlation, captured.getValue().metadata().commandId());

        when(store.load(id)).thenReturn(Optional.of(interrupted.apply(captured.getValue())));
        handler.handle(transfer(receiver, 3, arrival));
        verify(store, times(1)).append(any());

        assertThrows(IllegalArgumentException.class, () -> handler.handle(transfer(receiver, 2, arrival)));
        assertThrows(IllegalArgumentException.class, () -> handler.handle(transfer(driver, 3, arrival)));
        assertThrows(IllegalArgumentException.class, () -> handler.handle(transfer(receiver, 3, "soon")));
    }

    @Test
    void anAbsenceClosesTheAttemptOfAnArrivedDriverOnce() {
        var started = started(driver);
        var reached = started.apply(started.reachPickup(
                new ReachPickup(randomUUID(), id, 3, driver), randomUUID(), now));
        var absence = incident("SENDER_UNAVAILABLE", 1, List.of(Map.of("deliveryId", id, "parcelOnBoard", false)));
        when(store.load(id)).thenReturn(Optional.of(reached));
        handler.handle(absence);
        var captured = ArgumentCaptor.forClass(DeliveryAttemptFailed.class);
        verify(store).append(captured.capture());
        assertEquals(DeliveryOperation.PICKUP, captured.getValue().operation());
        assertEquals(1, captured.getValue().attempt());
        assertEquals(correlation, captured.getValue().metadata().commandId());

        when(store.load(id)).thenReturn(Optional.of(reached.apply(captured.getValue())));
        handler.handle(absence);
        // The other operation, and a driver who no longer has the delivery.
        when(store.load(id)).thenReturn(Optional.of(reached));
        handler.handle(incident("RECIPIENT_UNAVAILABLE", 1,
                List.of(Map.of("deliveryId", id, "parcelOnBoard", false))));
        when(store.load(id)).thenReturn(Optional.of(started(randomUUID())));
        handler.handle(absence);
        verify(store, times(1)).append(any());
    }

    private final DeliveryAssignment assignment = new DeliveryAssignment(driver, route);

    private Delivery atDropOff() {
        var delivery = started(driver);
        delivery = delivery.apply(delivery.reachPickup(
                new ReachPickup(randomUUID(), id, delivery.version(), driver), randomUUID(), now));
        delivery = delivery.apply(delivery.collect(
                new CollectParcel(randomUUID(), id, delivery.version(), driver), randomUUID(), now));
        delivery = delivery.apply(delivery.startDropOff(
                new StartDropOff(randomUUID(), id, delivery.version(), assignment), randomUUID(), now));
        return delivery.apply(delivery.reachDropOff(
                new ReachDropOff(randomUUID(), id, delivery.version(), driver), randomUUID(), now));
    }

    private Delivery absent(Delivery delivery) {
        return delivery.apply(delivery.failAttempt(new FailAttempt(randomUUID(), id, delivery.version(),
                assignment, delivery.arrivedFor()), randomUUID(), now));
    }

    // Returns the only new event, or null.
    private DeliveryEvent handled(Delivery delivery, MessageEnvelope message) {
        clearInvocations(store);
        when(store.load(id)).thenReturn(Optional.of(delivery));
        handler.handle(message);
        var captured = ArgumentCaptor.forClass(DeliveryEvent.class);
        verify(store, atMost(1)).append(captured.capture());
        return captured.getAllValues().stream().findFirst().orElse(null);
    }

    @Test
    void theStopsOfARouteChangeNoDelivery() {
        handler.handle(new MessageEnvelope(randomUUID(), "RouteUpdated", 1,
                new MessageEnvelope.Aggregate("Route", randomUUID(), 4), now, randomUUID(),
                departure("DeliveryAttemptsExhausted", 5).payload()));
        verifyNoInteractions(store);
    }

    @Test
    void exhaustedAttemptsCloseThePickupOrAskForTheReturn() {
        var exhausted = departure("DeliveryAttemptsExhausted", 5);
        var started = started(driver);
        var pickup = absent(started.apply(started.reachPickup(
                new ReachPickup(randomUUID(), id, 3, driver), randomUUID(), now)));
        var failed = handled(pickup, exhausted);
        assertInstanceOf(DeliveryFailed.class, failed);
        assertNull(handled(pickup.apply(failed), exhausted));

        var dropOff = absent(atDropOff());
        var required = handled(dropOff, exhausted);
        assertInstanceOf(DeliveryReturnRequired.class, required);
        assertNull(handled(dropOff.apply(required), exhausted));

        // Nothing has failed, or another driver has the delivery.
        assertNull(handled(started, exhausted));
        assertNull(handled(started(randomUUID()), exhausted));
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(departure("DeliveryAttemptsExhausted", 4)));
    }

    @Test
    void aRefusedParcelGoesBackAndTheSenderIsVisitedAgain() {
        var deliveries = List.<Object>of(Map.of("deliveryId", id, "parcelOnBoard", true));
        var refusal = incident("PARCEL_REFUSED", 1, deliveries);
        assertNull(handled(started(driver), refusal));
        var delivery = atDropOff();
        var required = handled(delivery, refusal);
        assertInstanceOf(DeliveryReturnRequired.class, required);
        delivery = delivery.apply(required);
        assertNull(handled(delivery, refusal));

        var request = departure("DeliveryReturnRequested", 6);
        var left = handled(delivery, request);
        assertInstanceOf(DeliveryReturnStarted.class, left);
        delivery = delivery.apply(left);
        assertNull(handled(delivery, request));
        delivery = delivery.apply(delivery.reachReturn(
                new ReachReturn(randomUUID(), id, delivery.version(), driver), randomUUID(), now));

        assertNull(handled(delivery, incident("RECIPIENT_UNAVAILABLE", 1, deliveries)));
        for (String reason : List.of("SENDER_UNAVAILABLE", "PARCEL_REFUSED")) {
            var missed = (DeliveryAttemptFailed) handled(delivery, incident(reason, 1, deliveries));
            assertEquals(DeliveryOperation.RETURN, missed.operation());
        }
    }

    @Test
    void aParcelThatCannotChangeHandsIsTriedAgainOrGoesBack() {
        var deliveries = List.<Object>of(Map.of("deliveryId", id, "parcelOnBoard", true));
        var started = started(driver);
        var atPickup = started.apply(started.reachPickup(
                new ReachPickup(randomUUID(), id, 3, driver), randomUUID(), now));
        for (String reason : List.of("PARCEL_NOT_COMPLIANT", "HANDOVER_FAILED")) {
            var report = incident(reason, 1, deliveries);
            // The driver has not arrived.
            assertNull(handled(started, report));

            // A failed attempt, not a closure.
            var missed = (DeliveryAttemptFailed) handled(atPickup, report);
            assertEquals(DeliveryOperation.PICKUP, missed.operation());
            assertEquals(1, missed.attempt());
            assertNull(handled(atPickup.apply(missed), report));

            var delivery = atDropOff();
            // A disagreement during a transfer decides nothing.
            assertNull(handled(delivery.apply(delivery.interrupt(new InterruptDelivery(
                    randomUUID(), id, delivery.version(), assignment), randomUUID(), now)), report));
            var required = handled(delivery, report);
            assertInstanceOf(DeliveryReturnRequired.class, required);

            delivery = delivery.apply(required);
            assertNull(handled(delivery, report));
            delivery = delivery.apply(delivery.startReturn(new StartReturn(
                    randomUUID(), id, delivery.version(), assignment), randomUUID(), now));
            delivery = delivery.apply(delivery.reachReturn(
                    new ReachReturn(randomUUID(), id, delivery.version(), driver), randomUUID(), now));
            missed = (DeliveryAttemptFailed) handled(delivery, report);
            assertEquals(DeliveryOperation.RETURN, missed.operation());
        }
    }

    @Test
    void theOtherIncidentsAreOnlyChecked() {
        handler.handle(incident("OTHER", 1, List.of(Map.of("deliveryId", id, "parcelOnBoard", true))));

        for (var invalid : List.of(
                incident(2, List.of(Map.of("deliveryId", id, "parcelOnBoard", true))),
                incident(1, List.of()), incident(1, List.of(Map.of("deliveryId", id))),
                incident(1, List.of(Map.of("deliveryId", "DLV-00123", "parcelOnBoard", true))))) {
            assertThrows(IllegalArgumentException.class, () -> handler.handle(invalid));
        }
        verifyNoInteractions(store, contacts);
    }

    private MessageEnvelope profile(Map<String, Object> vehicle) {
        return profile(vehicle, Map.of());
    }

    private MessageEnvelope profile(Map<String, Object> vehicle, Map<String, Object> account) {
        var payload = new HashMap<String, Object>(Map.of("firstName", "Youssef",
                "lastName", "Alami", "phoneNumber", "+212600000004",
                "depot", Map.of("code", "SALE"), "vehicle", vehicle));
        payload.putAll(account);
        return new MessageEnvelope(randomUUID(), "DriverUpdated", 1,
                new MessageEnvelope.Aggregate("Driver", driver, 3), now, correlation,
                JsonMapper.builder().build().valueToTree(payload));
    }

    @Test
    void aDriverEventKeepsOnlyTheContact() {
        handler.handle(profile(Map.of("brand", "Renault", "model", "Kangoo",
                "registrationNumber", "41235-A-1")));
        verify(contacts).save(new DriverContact(driver, 3, "Youssef", "Alami",
                "+212600000004", "Renault", "Kangoo", null));
        verifyNoInteractions(store);
    }

    @Test
    void theAccountOfADriverIsKept() {
        var vehicle = Map.<String, Object>of("brand", "Renault", "model", "Kangoo");
        handler.handle(profile(vehicle, Map.of("accountId", "account-1")));
        verify(contacts).save(new DriverContact(driver, 3, "Youssef", "Alami",
                "+212600000004", "Renault", "Kangoo", "account-1"));
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(profile(vehicle, Map.of("accountId", 7))));
    }

    @Test
    void anIncompleteDriverEventIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> handler.handle(profile(Map.of("brand", "Renault"))));
        verifyNoInteractions(contacts, store);
    }

    @Test
    void invalidSchemaNeverReachesTheStore() {
        assertThrows(IllegalArgumentException.class, () -> handler.handle(proposal(2)));
        verifyNoInteractions(store);
    }
}

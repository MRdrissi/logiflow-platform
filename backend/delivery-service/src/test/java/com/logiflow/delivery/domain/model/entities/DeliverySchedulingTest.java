package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.ReassignDelivery;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.exception.delivery.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static com.logiflow.delivery.domain.model.enums.DeliveryStatus.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

class DeliverySchedulingTest {

    private static final String OWNER = "client-001";
    private static final Instant NOW = Instant.parse("2027-01-10T09:00:00Z");
    private final UUID id = randomUUID();
    private final DeliveryAssignment first = new DeliveryAssignment(randomUUID(), randomUUID());
    private final DeliveryAssignment second = new DeliveryAssignment(randomUUID(), randomUUID());

    private final DeliveryCreated created = Delivery.create(
            createCommand(randomUUID(), OWNER, PICKUP, DESTINATION, PARCEL),
            id, REFERENCE, PRICE, randomUUID(), NOW
    );
    private final Delivery requested = Delivery.from(created);

    private DeliveryAssigned firstEvent() {
        return requested.assign(new AssignDelivery(randomUUID(), id, 1, first),
                randomUUID(), NOW.plusSeconds(1));
    }

    private ReassignDelivery change(int version) {
        return new ReassignDelivery(randomUUID(), id, version, second);
    }

    private CancelDelivery cancel(int version) {
        return new CancelDelivery(randomUUID(), id, OWNER, version, CANCELLATION);
    }

    private EventMetadata metadata(int version, String actor) {
        return new EventMetadata(randomUUID(), id, version, EventMetadata.SCHEMA_VERSION,
                NOW.plusSeconds(version - 1L), actor, randomUUID());
    }

    @Test
    void assignmentIsAnImmutableDecisionWithSystemMetadata() {
        UUID eventId = randomUUID();
        AssignDelivery command = new AssignDelivery(randomUUID(), id, 1, first);
        DeliveryAssigned event = requested.assign(command, eventId, NOW.plusSeconds(1));

        assertEquals(REQUESTED, requested.status());
        assertNull(requested.assignment());
        assertEquals(new EventMetadata(eventId, id, 2, 2, NOW.plusSeconds(1),
                "assignment-service", command.commandId()), event.metadata());

        Delivery scheduled = requested.apply(event);
        assertEquals(SCHEDULED, scheduled.status());
        assertEquals(first, scheduled.assignment());
        assertNull(scheduled.cancellation());
        assertEquals(2, scheduled.version());
        assertEquals(NOW, scheduled.createdAt());
        assertEquals(NOW.plusSeconds(1), scheduled.updatedAt());
    }

    @Test
    void reassignmentRecordsTheActualPreviousAssignmentAndPreservesTheOrder() {
        Delivery scheduled = requested.apply(firstEvent());
        ReassignDelivery command = change(2);
        DeliveryReassigned event = scheduled.reassign(command, randomUUID(), NOW.plusSeconds(2));

        assertEquals(first, event.previousAssignment());
        assertEquals(second, event.assignment());
        assertEquals(command.commandId(), event.metadata().commandId());
        assertEquals(first, scheduled.assignment());

        Delivery changed = scheduled.apply(event);
        assertEquals(SCHEDULED, changed.status());
        assertEquals(second, changed.assignment());
        assertEquals(3, changed.version());
        assertEquals(NOW.plusSeconds(2), changed.updatedAt());
        assertEquals(OWNER, changed.clientId());
        assertEquals(REFERENCE, changed.reference());
        assertEquals(PRICE, changed.price());
        assertEquals(QUOTE_ID, changed.quoteId());
        assertEquals(PICKUP, changed.pickup());
        assertEquals(DESTINATION, changed.destination());
        assertEquals(PARCEL, changed.parcel());
    }

    @Test
    void ownerCanCancelScheduledDeliveryWithoutChangingTheEarlierSnapshot() {
        Delivery scheduled = requested.apply(firstEvent());
        DeliveryCancelled event = scheduled.cancel(cancel(2), randomUUID(), NOW.plusSeconds(2));
        Delivery cancelled = scheduled.apply(event);

        assertEquals(OWNER, event.metadata().actorId());
        assertEquals(CANCELLED, cancelled.status());
        assertEquals(3, cancelled.version());
        assertEquals(CANCELLATION, cancelled.cancellation());
        assertNull(cancelled.assignment());
        assertEquals(first, scheduled.assignment());
    }

    @Test
    void replaysAssignmentReassignmentAndCancellationInOrder() {
        DeliveryAssigned assigned = firstEvent();
        Delivery scheduled = requested.apply(assigned);
        DeliveryReassigned changed = scheduled.reassign(change(2), randomUUID(), NOW.plusSeconds(2));
        Delivery current = Delivery.rehydrate(List.of(created, assigned, changed));
        assertEquals(second, current.assignment());
        assertEquals(SCHEDULED, current.status());

        DeliveryCancelled cancelled = current.cancel(cancel(3), randomUUID(), NOW.plusSeconds(3));
        Delivery end = Delivery.rehydrate(List.of(created, assigned, changed, cancelled));
        assertEquals(CANCELLED, end.status());
        assertEquals(4, end.version());
        assertEquals(CANCELLATION, end.cancellation());
        assertNull(end.assignment());
        assertEquals(PRICE, end.price());
        assertEquals(NOW, end.createdAt());
        assertEquals(NOW.plusSeconds(3), end.updatedAt());
    }

    @Test
    void oldSchemaTwoHistoryStillAllowsDirectCancellation() {
        DeliveryCancelled old = new DeliveryCancelled(
                new EventMetadata(randomUUID(), id, 2, 2, NOW.plusSeconds(1), OWNER, randomUUID()),
                CANCELLATION);
        Delivery result = Delivery.rehydrate(List.of(created, old));
        assertEquals(2, result.version());
        assertEquals(CANCELLED, result.status());
        assertNull(result.assignment());
        assertEquals(PRICE, result.price());
    }

    @Test
    void assignmentCommandsRejectWrongTargets() {
        AssignDelivery assign = new AssignDelivery(randomUUID(), randomUUID(), 1, first);
        ReassignDelivery reassign = new ReassignDelivery(randomUUID(), randomUUID(), 2, second);
        Delivery scheduled = requested.apply(firstEvent());
        assertThrows(IllegalArgumentException.class, () -> requested.assign(assign, randomUUID(), NOW));
        assertThrows(IllegalArgumentException.class, () -> scheduled.reassign(reassign, randomUUID(), NOW));
    }

    @Test
    void assignmentCommandsRequireIdentifiersPositiveVersionAndAssignment() {
        assertThrows(NullPointerException.class, () -> new AssignDelivery(null, id, 1, first));
        assertThrows(NullPointerException.class, () -> new AssignDelivery(randomUUID(), null, 1, first));
        assertThrows(NullPointerException.class, () -> new AssignDelivery(randomUUID(), id, 1, null));
        assertThrows(IllegalArgumentException.class, () -> new AssignDelivery(randomUUID(), id, 0, first));
        assertThrows(NullPointerException.class, () -> new ReassignDelivery(null, id, 2, second));
        assertThrows(NullPointerException.class, () -> new ReassignDelivery(randomUUID(), null, 2, second));
        assertThrows(NullPointerException.class, () -> new ReassignDelivery(randomUUID(), id, 2, null));
        assertThrows(IllegalArgumentException.class, () -> new ReassignDelivery(randomUUID(), id, -1, second));
    }

    @Test
    void staleCommandsCannotOverwriteANewerSnapshot() {
        Delivery scheduled = requested.apply(firstEvent());
        assertThrows(DeliveryVersionConflictException.class, () -> scheduled.assign(
                new AssignDelivery(randomUUID(), id, 1, second), randomUUID(), NOW));
        assertThrows(DeliveryVersionConflictException.class, () -> scheduled.reassign(change(1), randomUUID(), NOW));
        assertThrows(DeliveryVersionConflictException.class, () -> scheduled.cancel(cancel(1), randomUUID(), NOW));
        Delivery changed = scheduled.apply(scheduled.reassign(change(2), randomUUID(), NOW.plusSeconds(2)));
        assertThrows(DeliveryVersionConflictException.class, () -> changed.cancel(cancel(2), randomUUID(), NOW));
    }

    @Test
    void cannotAssignTwiceEvenWithCorrectNextVersion() {
        DeliveryAssigned assigned = firstEvent();
        Delivery scheduled = requested.apply(assigned);
        assertThrows(InvalidDeliveryStateException.class, () -> scheduled.assign(
                new AssignDelivery(randomUUID(), id, 2, second), randomUUID(), NOW));
        DeliveryAssigned duplicate = new DeliveryAssigned(metadata(3, "assignment-service"), second);
        assertThrows(InvalidDeliveryStateException.class,
                () -> Delivery.rehydrate(List.of(created, assigned, duplicate)));
    }

    @Test
    void cannotReassignBeforeAssignmentOrRepeatTheSamePair() {
        assertThrows(InvalidDeliveryStateException.class, () -> requested.reassign(change(1), randomUUID(), NOW));
        Delivery scheduled = requested.apply(firstEvent());
        DeliveryAssignment same = new DeliveryAssignment(first.driverId(), first.routeId());
        assertThrows(InvalidDeliveryStateException.class, () -> scheduled.reassign(
                new ReassignDelivery(randomUUID(), id, 2, same), randomUUID(), NOW));
    }

    @Test
    void rejectsReassignmentIfPreviousRouteDoesNotMatchHistory() {
        DeliveryAssignment wrong = new DeliveryAssignment(first.driverId(), randomUUID());
        DeliveryReassigned broken = new DeliveryReassigned(metadata(3, "assignment-service"), wrong, second);
        assertThrows(InvalidDeliveryStateException.class,
                () -> Delivery.rehydrate(List.of(created, firstEvent(), broken)));
    }

    @Test
    void scheduledCancellationStillRequiresOwnershipOnDecisionAndReplay() {
        DeliveryAssigned assigned = firstEvent();
        Delivery scheduled = requested.apply(assigned);
        CancelDelivery other = new CancelDelivery(randomUUID(), id, "other-client", 2, CANCELLATION);
        assertThrows(DeliveryOwnershipException.class, () -> scheduled.cancel(other, randomUUID(), NOW));
        DeliveryCancelled invalid = new DeliveryCancelled(metadata(3, "other-client"), CANCELLATION);
        assertThrows(DeliveryOwnershipException.class,
                () -> Delivery.rehydrate(List.of(created, assigned, invalid)));
    }

    @Test
    void cancellationIsTerminalForCommandsAndEvents() {
        Delivery scheduled = requested.apply(firstEvent());
        Delivery cancelled = scheduled.apply(scheduled.cancel(cancel(2), randomUUID(), NOW.plusSeconds(2)));
        assertThrows(InvalidDeliveryStateException.class, () -> cancelled.assign(
                new AssignDelivery(randomUUID(), id, 3, first), randomUUID(), NOW));
        assertThrows(InvalidDeliveryStateException.class, () -> cancelled.reassign(change(3), randomUUID(), NOW));
        assertThrows(InvalidDeliveryStateException.class, () -> cancelled.cancel(cancel(3), randomUUID(), NOW));
        assertThrows(InvalidDeliveryStateException.class, () -> cancelled.apply(
                new DeliveryAssigned(metadata(4, "assignment-service"), first)));
        assertThrows(InvalidDeliveryStateException.class, () -> cancelled.apply(
                new DeliveryReassigned(metadata(4, "assignment-service"), first, second)));
    }

    @Test
    void replayRejectsClientAuthoredAssignments() {
        DeliveryAssigned forged = new DeliveryAssigned(metadata(2, OWNER), first);
        assertThrows(IllegalArgumentException.class, () -> Delivery.rehydrate(List.of(created, forged)));
        DeliveryReassigned invalid = new DeliveryReassigned(metadata(3, OWNER), first, second);
        assertThrows(IllegalArgumentException.class, () -> Delivery.rehydrate(List.of(created, firstEvent(), invalid)));
    }

    @Test
    void replayRejectsDuplicateEventIdEvenWithConsecutiveVersions() {
        DeliveryAssigned assigned = firstEvent();
        EventMetadata reused = new EventMetadata(assigned.metadata().eventId(), id, 3, 2,
                NOW.plusSeconds(2), "assignment-service", randomUUID());
        DeliveryReassigned invalid = new DeliveryReassigned(reused, first, second);
        assertThrows(IllegalArgumentException.class, () -> Delivery.rehydrate(List.of(created, assigned, invalid)));
    }

    private StartPickup start(int version, DeliveryAssignment assignment) {
        return new StartPickup(randomUUID(), id, version, assignment);
    }

    @Test
    void aStartedPickupCanNoLongerBeCancelledOrReassigned() {
        Delivery scheduled = requested.apply(firstEvent());
        var command = start(2, first);
        DeliveryPickupStarted event = scheduled.startPickup(command, randomUUID(), NOW.plusSeconds(2));
        assertEquals(first.driverId().toString(), event.metadata().actorId());
        assertEquals(command.commandId(), event.metadata().commandId());

        Delivery pickingUp = scheduled.apply(event);
        assertEquals(PICKING_UP, pickingUp.status());
        assertEquals(first, pickingUp.assignment());
        assertEquals(3, pickingUp.version());
        assertNull(pickingUp.cancellation());
        // The client saw version 2, then reloads: both attempts are refused.
        assertThrows(DeliveryVersionConflictException.class, () ->
                pickingUp.cancel(cancel(2), randomUUID(), NOW.plusSeconds(3)));
        assertThrows(InvalidDeliveryStateException.class, () ->
                pickingUp.cancel(cancel(3), randomUUID(), NOW.plusSeconds(3)));
        assertThrows(InvalidDeliveryStateException.class, () ->
                pickingUp.reassign(change(3), randomUUID(), NOW.plusSeconds(3)));
        assertThrows(InvalidDeliveryStateException.class, () ->
                pickingUp.startPickup(start(3, first), randomUUID(), NOW.plusSeconds(3)));
    }

    @Test
    void aCancelledDeliveryRefusesTheDeparture() {
        Delivery scheduled = requested.apply(firstEvent());
        Delivery cancelled = scheduled.apply(scheduled.cancel(cancel(2), randomUUID(), NOW.plusSeconds(2)));
        assertThrows(DeliveryVersionConflictException.class, () ->
                cancelled.startPickup(start(2, first), randomUUID(), NOW.plusSeconds(3)));
        assertThrows(InvalidDeliveryStateException.class, () ->
                cancelled.startPickup(start(3, first), randomUUID(), NOW.plusSeconds(3)));
    }

    @Test
    void onlyTheAssignedDriverCanStartThePickup() {
        assertThrows(InvalidDeliveryStateException.class, () ->
                requested.startPickup(start(1, first), randomUUID(), NOW.plusSeconds(1)));
        Delivery scheduled = requested.apply(firstEvent());
        assertThrows(InvalidDeliveryStateException.class, () ->
                scheduled.startPickup(start(2, second), randomUUID(), NOW.plusSeconds(2)));
        assertThrows(IllegalArgumentException.class, () ->
                scheduled.apply(new DeliveryPickupStarted(metadata(3, OWNER), first)));
    }
}

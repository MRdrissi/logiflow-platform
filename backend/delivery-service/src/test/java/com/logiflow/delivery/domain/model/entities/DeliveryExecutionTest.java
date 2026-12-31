package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CollectParcel;
import com.logiflow.delivery.domain.command.CompleteDelivery;
import com.logiflow.delivery.domain.command.ConfirmReturn;
import com.logiflow.delivery.domain.command.FailAttempt;
import com.logiflow.delivery.domain.command.FailDelivery;
import com.logiflow.delivery.domain.command.InterruptDelivery;
import com.logiflow.delivery.domain.command.StartDropOff;
import com.logiflow.delivery.domain.command.ReachDropOff;
import com.logiflow.delivery.domain.command.ReachPickup;
import com.logiflow.delivery.domain.command.ReachReturn;
import com.logiflow.delivery.domain.command.ReassignDelivery;
import com.logiflow.delivery.domain.command.RequireReturn;
import com.logiflow.delivery.domain.command.ResumeDelivery;
import com.logiflow.delivery.domain.command.StartDropOff;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.command.StartReturn;
import com.logiflow.delivery.domain.command.VerifyRecipient;
import com.logiflow.delivery.domain.event.*;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

import static java.util.Map.entry;
import static com.logiflow.delivery.DeliveryFixtures.*;
import static com.logiflow.delivery.domain.model.enums.DeliveryStatus.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryExecutionTest {

    private static final String OWNER = "client-001";
    private static final String SYSTEM = "execution-service";
    private static final Instant NOW = Instant.parse("2027-01-10T09:00:00Z");

    private static final Map<String, BiFunction<EventMetadata, DeliveryAssignment, DeliveryEvent>> STEPS = Map.ofEntries(
            entry("start", DeliveryPickupStarted::new), entry("reach", DeliveryPickupReached::new),
            entry("collect", DeliveryCollected::new), entry("leave", DeliveryDropOffStarted::new),
            entry("arrive", DeliveryDropOffReached::new), entry("verify", DeliveryRecipientVerified::new),
            entry("complete", DeliveryCompleted::new), entry("interrupt", DeliveryInterrupted::new),
            entry("require", DeliveryReturnRequired::new), entry("leaveBack", DeliveryReturnStarted::new),
            entry("arriveBack", DeliveryReturnReached::new), entry("giveBack", DeliveryReturned::new),
            entry("fail", DeliveryFailed::new));

    private static final String[] REFUSED = {"start", "reach", "collect", "leave", "arrive", "require"};

    private final UUID id = randomUUID();
    private final DeliveryAssignment assignment = new DeliveryAssignment(randomUUID(), randomUUID());

    private EventMetadata metadata(int version, String actor) {
        return new EventMetadata(randomUUID(), id, version, EventMetadata.SCHEMA_VERSION,
                NOW.plusSeconds(version), actor, randomUUID());
    }

    private DeliveryEvent event(String step, int version) {
        boolean system = Set.of("interrupt", "require", "fail").contains(step);
        String actor = system ? SYSTEM : assignment.driverId().toString();
        return STEPS.get(step).apply(metadata(version, actor), assignment);
    }

    private List<DeliveryEvent> history(String... steps) {
        List<DeliveryEvent> events = new ArrayList<>(List.of(
                new DeliveryCreated(metadata(1, OWNER), OWNER, REFERENCE, PICKUP, DESTINATION,
                        PARCEL, QUOTE_ID, PRICE),
                new DeliveryAssigned(metadata(2, "assignment-service"), assignment)));
        for (String step : steps) {
            events.add(event(step, events.size() + 1));
        }
        return events;
    }

    private Delivery after(String... steps) {
        return Delivery.rehydrate(history(steps));
    }

    @Test
    void eachStepLeadsToItsStatusAndTheDriverStaysUntilTheEnd() {
        String[] steps = {"start", "reach", "collect", "leave", "arrive", "verify", "complete"};
        DeliveryStatus[] statuses = {PICKING_UP, PICKING_UP, IN_TRANSIT, IN_TRANSIT, IN_TRANSIT,
                IN_TRANSIT, DELIVERED};
        Delivery delivery = after();
        for (int index = 0; index < steps.length; index++) {
            delivery = delivery.apply(event(steps[index], index + 3));
            assertEquals(statuses[index], delivery.status(), steps[index]);
            assertEquals(index + 3, delivery.version());
            assertEquals(delivery.status() == DELIVERED ? null : assignment, delivery.assignment());
        }
        assertNull(delivery.step());
        assertEquals(NOW.plusSeconds(9), delivery.updatedAt());
        assertEquals(PRICE, delivery.price());
    }

    // Every step is tried from every situation: only the listed ones are accepted.
    @Test
    void everyOtherTransitionIsRefused() {
        Map<List<String>, Set<String>> accepted = new HashMap<>(Map.of(
                List.of("start"), Set.of("reach", "interrupt"),
                List.of("start", "reach"), Set.of("collect", "interrupt"),
                List.of("start", "reach", "collect"), Set.of("leave", "interrupt"),
                List.of("start", "reach", "collect", "leave"), Set.of("arrive", "interrupt"),
                List.of("start", "reach", "collect", "leave", "arrive"), Set.of("verify", "interrupt", "require"),
                List.of("start", "reach", "collect", "leave", "arrive", "verify"),
                Set.of("complete", "interrupt", "require"),
                List.of("start", "reach", "collect", "leave", "arrive", "verify", "complete"), Set.of(),
                List.of("start", "interrupt"), Set.of(),
                List.of("start", "reach", "collect", "interrupt"), Set.of()));
        accepted.put(List.of(), Set.of("start"));
        List<String> returned = new ArrayList<>(List.of(REFUSED));
        accepted.put(List.copyOf(returned), Set.of("leaveBack", "interrupt"));
        returned.add("leaveBack");
        accepted.put(List.copyOf(returned), Set.of("arriveBack", "interrupt"));
        returned.add("arriveBack");
        accepted.put(List.copyOf(returned), Set.of("giveBack", "interrupt"));
        returned.addAll(List.of("giveBack", "fail"));
        accepted.put(List.copyOf(returned), Set.of());

        accepted.forEach((past, allowed) -> {
            Delivery delivery = after(past.toArray(String[]::new));
            for (String step : STEPS.keySet()) {
                String label = past + " then " + step;
                if (allowed.contains(step)) {
                    assertDoesNotThrow(() -> delivery.apply(event(step, delivery.version() + 1)), label);
                } else {
                    // Refused by the event when its version is too low, by the aggregate otherwise.
                    assertThrows(RuntimeException.class,
                            () -> delivery.apply(event(step, delivery.version() + 1)), label);
                }
            }
        });
    }

    @Test
    void anInterruptedTransportResumesWithTheDriverWhoReceivedTheParcel() {
        var receiver = new DeliveryAssignment(randomUUID(), randomUUID());
        Instant arrival = NOW.plusSeconds(3600);
        // The vehicle broke down on the way to the recipient.
        Delivery stopped = after("start", "reach", "collect", "leave", "interrupt");
        var command = new ResumeDelivery(randomUUID(), id, 7, assignment, receiver, arrival);

        DeliveryResumed event = stopped.resume(command, randomUUID(), NOW);
        assertEquals(SYSTEM, event.metadata().actorId());
        assertEquals(assignment, event.previousAssignment());
        assertEquals(arrival, event.estimatedArrivalAt());

        Delivery resumed = stopped.apply(event);
        assertEquals(IN_TRANSIT, resumed.status());
        assertEquals(receiver, resumed.assignment());
        assertFalse(resumed.interrupted());

        // The departure starts again, for the new driver only.
        assertThrows(InvalidDeliveryStateException.class, () -> resumed.startDropOff(
                new StartDropOff(randomUUID(), id, 8, assignment), randomUUID(), NOW));
        assertEquals(receiver, resumed.startDropOff(
                new StartDropOff(randomUUID(), id, 8, receiver), randomUUID(), NOW).assignment());

        // Not interrupted, not collected, or interrupted with another driver.
        for (Delivery refused : List.of(after("start", "reach", "collect"), after("start", "interrupt"), resumed)) {
            assertThrows(InvalidDeliveryStateException.class, () -> refused.resume(new ResumeDelivery(
                    randomUUID(), id, refused.version(), assignment, receiver, arrival), randomUUID(), NOW));
        }
        assertThrows(InvalidDeliveryStateException.class, () -> stopped.resume(new ResumeDelivery(
                randomUUID(), id, 7, receiver, assignment, arrival), randomUUID(), NOW));
        assertThrows(IllegalArgumentException.class, () -> stopped.apply(new DeliveryResumed(
                metadata(8, receiver.driverId().toString()), assignment, receiver, arrival)));
    }

    @Test
    void aReturnInterruptedByABreakdownResumesTowardsTheSender() {
        var receiver = new DeliveryAssignment(randomUUID(), randomUUID());
        for (Delivery stopped : List.of(then(after(REFUSED), "interrupt"),
                then(after(REFUSED), "leaveBack", "arriveBack", "interrupt"))) {
            int version = stopped.version();
            Delivery resumed = stopped.apply(stopped.resume(new ResumeDelivery(randomUUID(), id, version,
                    assignment, receiver, NOW), randomUUID(), NOW));
            assertTrue(resumed.returning());
            assertThrows(InvalidDeliveryStateException.class, () -> resumed.startDropOff(
                    new StartDropOff(randomUUID(), id, version + 1, receiver), randomUUID(), NOW));
            assertThrows(InvalidDeliveryStateException.class, () -> resumed.startReturn(
                    new StartReturn(randomUUID(), id, version + 1, assignment), randomUUID(), NOW));
            assertEquals(receiver, resumed.startReturn(
                    new StartReturn(randomUUID(), id, version + 1, receiver), randomUUID(), NOW).assignment());
        }
    }

    @Test
    void onlyTheAssignedDriverArrivesOnceAtTheStartedPickup() {
        Delivery started = after("start");
        DeliveryPickupReached event = started.reachPickup(
                new ReachPickup(randomUUID(), id, 3, assignment.driverId()), randomUUID(), NOW);
        assertEquals(assignment, event.assignment());
        assertEquals(assignment.driverId().toString(), event.metadata().actorId());

        Delivery reached = started.apply(event);
        assertEquals(PICKING_UP, reached.status());
        assertThrows(InvalidDeliveryStateException.class, () -> started.reachPickup(
                new ReachPickup(randomUUID(), id, 3, randomUUID()), randomUUID(), NOW));
        for (Delivery other : List.of(after(), reached, after("start", "interrupt"))) {
            assertThrows(InvalidDeliveryStateException.class, () -> other.reachPickup(
                    new ReachPickup(randomUUID(), id, other.version(), assignment.driverId()),
                    randomUUID(), NOW));
        }
    }

    @Test
    void onlyTheAssignedDriverCollectsAfterTheArrival() {
        Delivery reached = after("start", "reach");
        DeliveryCollected event = reached.collect(
                new CollectParcel(randomUUID(), id, 4, assignment.driverId()), randomUUID(), NOW);
        Delivery collected = reached.apply(event);
        assertEquals(IN_TRANSIT, collected.status());
        assertEquals(assignment, collected.assignment());

        assertThrows(InvalidDeliveryStateException.class, () -> reached.collect(
                new CollectParcel(randomUUID(), id, 4, randomUUID()), randomUUID(), NOW));
        for (Delivery other : List.of(after("start"), collected, after("start", "reach", "interrupt"))) {
            assertThrows(InvalidDeliveryStateException.class, () -> other.collect(
                    new CollectParcel(randomUUID(), id, other.version(), assignment.driverId()),
                    randomUUID(), NOW));
        }
    }

    @Test
    void onlyTheDriverWithTheParcelGoesToTheDropOff() {
        Delivery collected = after("start", "reach", "collect");
        Delivery started = collected.apply(collected.startDropOff(
                new StartDropOff(randomUUID(), id, 5, assignment), randomUUID(), NOW));
        Delivery reached = started.apply(started.reachDropOff(
                new ReachDropOff(randomUUID(), id, 6, assignment.driverId()), randomUUID(), NOW));
        assertEquals(IN_TRANSIT, started.status());
        assertEquals(IN_TRANSIT, reached.status());
        assertEquals(assignment, reached.assignment());

        var another = new DeliveryAssignment(randomUUID(), assignment.routeId());
        assertThrows(InvalidDeliveryStateException.class, () -> collected.startDropOff(
                new StartDropOff(randomUUID(), id, 5, another), randomUUID(), NOW));
        assertThrows(InvalidDeliveryStateException.class, () -> started.reachDropOff(
                new ReachDropOff(randomUUID(), id, 6, another.driverId()), randomUUID(), NOW));
        for (Delivery other : List.of(after("start", "reach"), reached)) {
            assertThrows(InvalidDeliveryStateException.class, () -> other.startDropOff(
                    new StartDropOff(randomUUID(), id, other.version(), assignment), randomUUID(), NOW));
            assertThrows(InvalidDeliveryStateException.class, () -> other.reachDropOff(
                    new ReachDropOff(randomUUID(), id, other.version(), assignment.driverId()),
                    randomUUID(), NOW));
        }
    }

    @Test
    void theRecipientIsVerifiedOnceBeforeTheHandover() {
        Delivery reached = after("start", "reach", "collect", "leave", "arrive");
        var command = new VerifyRecipient(randomUUID(), id, 7, assignment.driverId());
        Delivery verified = reached.apply(reached.verifyRecipient(command, randomUUID(), NOW));
        assertEquals(IN_TRANSIT, verified.status());
        assertEquals(assignment, verified.assignment());

        assertThrows(InvalidDeliveryStateException.class, () -> reached.verifyRecipient(
                new VerifyRecipient(randomUUID(), id, 7, randomUUID()), randomUUID(), NOW));
        for (Delivery other : List.of(after("start", "reach", "collect", "leave"), verified,
                after("start", "reach", "collect", "leave", "arrive", "interrupt"))) {
            assertThrows(InvalidDeliveryStateException.class, () -> other.verifyRecipient(
                    new VerifyRecipient(randomUUID(), id, other.version(), assignment.driverId()),
                    randomUUID(), NOW));
        }
    }

    @Test
    void onlyAVerifiedRecipientReceivesTheParcel() {
        Delivery verified = after("start", "reach", "collect", "leave", "arrive", "verify");
        var event = verified.complete(
                new CompleteDelivery(randomUUID(), id, 8, assignment.driverId()), randomUUID(), NOW);
        Delivery delivered = verified.apply(event);
        assertEquals(DELIVERED, delivered.status());
        assertNull(delivered.assignment());
        assertEquals(NOW, event.metadata().occurredAt());

        assertThrows(InvalidDeliveryStateException.class, () -> verified.complete(
                new CompleteDelivery(randomUUID(), id, 8, randomUUID()), randomUUID(), NOW));
        for (Delivery other : List.of(after("start", "reach", "collect", "leave", "arrive"), delivered,
                after("start", "reach", "collect", "leave", "arrive", "verify", "interrupt"))) {
            assertThrows(InvalidDeliveryStateException.class, () -> other.complete(
                    new CompleteDelivery(randomUUID(), id, other.version(), assignment.driverId()),
                    randomUUID(), NOW));
        }
        assertThrows(InvalidDeliveryStateException.class, () -> delivered.cancel(
                new CancelDelivery(randomUUID(), id, OWNER, 9, CANCELLATION), randomUUID(), NOW));
    }

    @Test
    void aStepOutOfOrderIsAStateErrorEvenWithAPlausibleVersion() {
        Delivery delivered = after("start", "reach", "collect", "leave", "arrive", "verify", "complete");
        for (String step : STEPS.keySet()) {
            // Never before version 11.
            if (step.equals("giveBack")) continue;
            assertThrows(InvalidDeliveryStateException.class, () -> delivered.apply(event(step, 10)), step);
        }
    }

    @Test
    void anInterruptionKeepsTheStatusAndTheDriverInCharge() {
        Delivery interrupted = after("start", "reach", "collect", "interrupt");
        assertTrue(interrupted.interrupted());
        assertEquals(IN_TRANSIT, interrupted.status());
        assertEquals(assignment, interrupted.assignment());
        assertFalse(after("start", "reach", "collect").interrupted());
    }

    @Test
    void aCollectedParcelCannotFailBeforeItsReturn() {
        for (Delivery delivery : List.of(after("start", "reach", "collect"), after(REFUSED),
                then(after(REFUSED), "leaveBack", "arriveBack"))) {
            assertThrows(InvalidDeliveryStateException.class, () -> delivery.fail(
                    new FailDelivery(randomUUID(), id, delivery.version(), assignment), randomUUID(), NOW));
            assertThrows(InvalidDeliveryStateException.class, () -> then(delivery, "fail"));
        }
        Delivery returned = then(after(REFUSED), "leaveBack", "arriveBack", "giveBack");
        assertEquals(IN_TRANSIT, returned.status());
        Delivery failed = returned.apply(returned.fail(
                new FailDelivery(randomUUID(), id, returned.version(), assignment), randomUUID(), NOW));
        assertEquals(FAILED, failed.status());
        assertNull(failed.assignment());
    }

    // Two attempts at the drop-off, then the sender is absent too.
    @Test
    void aReturnFollowsAFailedDropOffAndIsTriedUntilItSucceeds() {
        Delivery collected = after("start", "reach", "collect");
        assertThrows(InvalidDeliveryStateException.class, () -> collected.requireReturn(
                new RequireReturn(randomUUID(), id, 5, assignment), randomUUID(), NOW));
        Delivery exhausted = collected;
        for (int attempt = 1; attempt <= 2; attempt++) {
            exhausted = absent(then(exhausted, "leave", "arrive"), DeliveryOperation.DROP_OFF);
        }
        var required = exhausted.requireReturn(
                new RequireReturn(randomUUID(), id, exhausted.version(), assignment), randomUUID(), NOW);
        assertEquals(SYSTEM, required.metadata().actorId());
        Delivery returning = exhausted.apply(required);
        assertTrue(returning.returning());
        assertEquals(assignment, returning.assignment());
        assertEquals(0, returning.failedAttempts());
        assertThrows(InvalidDeliveryStateException.class, () -> then(returning, "leave"));
        assertThrows(InvalidDeliveryStateException.class, () -> returning.startReturn(new StartReturn(
                randomUUID(), id, returning.version(), reassignment(returning).assignment()), randomUUID(), NOW));

        Delivery back = returning;
        for (int attempt = 1; attempt <= 3; attempt++) {
            back = back.apply(back.startReturn(new StartReturn(
                    randomUUID(), id, back.version(), assignment), randomUUID(), NOW));
            back = back.apply(back.reachReturn(new ReachReturn(
                    randomUUID(), id, back.version(), assignment.driverId()), randomUUID(), NOW));
            if (attempt < 3) back = absent(back, DeliveryOperation.RETURN);
        }
        assertEquals(2, back.failedAttempts());
        Delivery atSender = back;
        assertThrows(InvalidDeliveryStateException.class, () -> atSender.confirmReturn(new ConfirmReturn(
                randomUUID(), id, atSender.version(), randomUUID()), randomUUID(), NOW));
        var returned = atSender.confirmReturn(new ConfirmReturn(
                randomUUID(), id, atSender.version(), assignment.driverId()), randomUUID(), NOW);
        assertEquals(assignment.driverId().toString(), returned.metadata().actorId());
        assertEquals(FAILED, then(atSender.apply(returned), "fail").status());
    }

    @Test
    void aBreakdownStillHoldsWhenTheReturnIsRequired() {
        Delivery interrupted = then(absent(after("start", "reach", "collect", "leave", "arrive"),
                DeliveryOperation.DROP_OFF), "interrupt", "require");
        assertTrue(interrupted.interrupted());
        assertTrue(interrupted.returning());
        assertThrows(InvalidDeliveryStateException.class, () -> then(interrupted, "leaveBack"));
    }

    @Test
    void onlyAFailedPickupIsClosedBeforeTheCollection() {
        for (Delivery delivery : List.of(after(), after("start"), after("start", "reach"))) {
            assertThrows(InvalidDeliveryStateException.class, () -> delivery.fail(
                    new FailDelivery(randomUUID(), id, delivery.version(), assignment), randomUUID(), NOW));
        }
        Delivery failed = then(absent(after("start", "reach"), DeliveryOperation.PICKUP), "fail");
        assertEquals(FAILED, failed.status());
        assertNull(failed.assignment());
        assertThrows(InvalidDeliveryStateException.class, () -> failed.cancel(
                new CancelDelivery(randomUUID(), id, OWNER, failed.version(), CANCELLATION), randomUUID(), NOW));
        assertThrows(InvalidDeliveryStateException.class,
                () -> failed.reassign(reassignment(failed), randomUUID(), NOW));
    }

    @Test
    void theDriverCannotForceAnInterruptionOrAFailure() {
        Delivery started = after("start");
        String driver = assignment.driverId().toString();
        Delivery absent = absent(after("start", "reach"), DeliveryOperation.PICKUP);
        assertThrows(IllegalArgumentException.class,
                () -> absent.apply(new DeliveryFailed(metadata(6, driver), assignment)));
        assertThrows(IllegalArgumentException.class, () -> after("start", "reach", "collect", "leave", "arrive")
                .apply(new DeliveryReturnRequired(metadata(8, driver), assignment)));
        assertThrows(IllegalArgumentException.class,
                () -> started.apply(new DeliveryInterrupted(metadata(4, driver), assignment)));
        assertThrows(IllegalArgumentException.class,
                () -> started.apply(new DeliveryPickupReached(metadata(4, OWNER), assignment)));
    }

    @Test
    void anotherDriverOrRouteIsRefused() {
        var other = new DeliveryAssignment(randomUUID(), assignment.routeId());
        var event = new DeliveryPickupReached(metadata(4, other.driverId().toString()), other);
        assertThrows(InvalidDeliveryStateException.class, () -> after("start").apply(event));
    }

    @Test
    void theClientCannotCancelOnceStarted() {
        for (String[] steps : new String[][]{{"start"}, {"start", "reach", "collect"},
                {"start", "interrupt"}, {"start", "reach", "collect", "interrupt"}, REFUSED}) {
            Delivery delivery = after(steps);
            var cancel = new CancelDelivery(randomUUID(), id, OWNER, delivery.version(), CANCELLATION);
            assertThrows(InvalidDeliveryStateException.class, () -> delivery.cancel(cancel, randomUUID(), NOW));
        }
    }

    private Delivery absent(Delivery delivery, DeliveryOperation operation) {
        var event = delivery.failAttempt(new FailAttempt(
                randomUUID(), id, delivery.version(), assignment, operation), randomUUID(), NOW);
        assertEquals(SYSTEM, event.metadata().actorId());
        assertEquals(delivery.failedAttempts() + 1, event.attempt());
        return delivery.apply(event);
    }

    private Delivery then(Delivery delivery, String... steps) {
        for (String step : steps) {
            delivery = delivery.apply(event(step, delivery.version() + 1));
        }
        return delivery;
    }

    @Test
    void eachOperationHasTwoAttemptsAndAnAbsenceClosesNothing() {
        Delivery first = absent(after("start", "reach"), DeliveryOperation.PICKUP);
        assertEquals(PICKING_UP, first.status());
        assertEquals(assignment, first.assignment());
        assertTrue(first.awaitsDeparture());
        assertFalse(first.attemptsExhausted());
        assertThrows(InvalidDeliveryStateException.class, () -> first.cancel(
                new CancelDelivery(randomUUID(), id, OWNER, first.version(), CANCELLATION), randomUUID(), NOW));

        // The pickup succeeds at the second attempt: the drop-off starts its own count.
        Delivery dropOff = absent(then(first, "start", "reach", "collect", "leave", "arrive", "verify"),
                DeliveryOperation.DROP_OFF);
        assertEquals(1, dropOff.failedAttempts());
        assertEquals(IN_TRANSIT, dropOff.status());
        Delivery exhausted = absent(then(dropOff, "leave", "arrive"), DeliveryOperation.DROP_OFF);
        assertTrue(exhausted.attemptsExhausted());
        assertEquals(IN_TRANSIT, exhausted.status());
        assertEquals(assignment, exhausted.assignment());
        assertThrows(InvalidDeliveryStateException.class, () -> then(exhausted, "leave"));
        assertThrows(InvalidDeliveryStateException.class, () -> exhausted.startDropOff(
                new StartDropOff(randomUUID(), id, exhausted.version(), assignment), randomUUID(), NOW));
        assertEquals(DELIVERED, then(dropOff, "leave", "arrive", "verify", "complete").status());
    }

    @Test
    void anotherDriverDoesNotStartTheAttemptsAgain() {
        Delivery first = absent(after("start", "reach"), DeliveryOperation.PICKUP);
        Delivery taken = first.apply(first.reassign(reassignment(first), randomUUID(), NOW));
        assertEquals(1, taken.failedAttempts());
        Delivery second = absent(then(first, "start", "reach"), DeliveryOperation.PICKUP);
        assertTrue(second.attemptsExhausted());
        assertThrows(InvalidDeliveryStateException.class, () -> then(second, "start"));
        // The system may still close it.
        assertEquals(FAILED, then(second, "fail").status());
    }

    @Test
    void anAbsenceNeedsAnArrivalForTheSameOperation() {
        for (String[] steps : new String[][]{{"start"}, {"start", "reach", "interrupt"},
                {"start", "reach", "collect"}, {"start", "reach", "collect", "leave"}}) {
            Delivery delivery = after(steps);
            for (DeliveryOperation operation : DeliveryOperation.values()) {
                assertThrows(InvalidDeliveryStateException.class, () -> absent(delivery, operation));
            }
        }
        assertThrows(InvalidDeliveryStateException.class,
                () -> absent(after("start", "reach"), DeliveryOperation.DROP_OFF));
        assertThrows(InvalidDeliveryStateException.class, () -> after("start", "reach").apply(
                new DeliveryAttemptFailed(metadata(5, SYSTEM), assignment, DeliveryOperation.PICKUP, 2)));
        assertThrows(IllegalArgumentException.class, () -> after("start", "reach").apply(new DeliveryAttemptFailed(
                metadata(5, assignment.driverId().toString()), assignment, DeliveryOperation.PICKUP, 1)));
    }

    private ReassignDelivery reassignment(Delivery delivery) {
        return new ReassignDelivery(randomUUID(), id, delivery.version(),
                new DeliveryAssignment(randomUUID(), randomUUID()));
    }

    @Test
    void anotherDriverStartsAnEngagedPickupAgain() {
        for (String[] steps : new String[][]{{"start"}, {"start", "reach"}, {"start", "reach", "interrupt"}}) {
            Delivery delivery = after(steps);
            var command = reassignment(delivery);
            Delivery taken = delivery.apply(delivery.reassign(command, randomUUID(), NOW));
            // Still engaged for the client, who cannot cancel, but not started by the new driver.
            assertEquals(PICKING_UP, taken.status());
            assertEquals(command.assignment(), taken.assignment());
            assertTrue(taken.awaitsDeparture());
            assertFalse(taken.interrupted());
            assertThrows(InvalidDeliveryStateException.class, () -> taken.cancel(
                    new CancelDelivery(randomUUID(), id, OWNER, taken.version(), CANCELLATION), randomUUID(), NOW));
            assertThrows(InvalidDeliveryStateException.class, () -> taken.collect(
                    new CollectParcel(randomUUID(), id, taken.version(), command.assignment().driverId()),
                    randomUUID(), NOW));
            assertThrows(InvalidDeliveryStateException.class, () -> taken.startPickup(
                    new StartPickup(randomUUID(), id, taken.version(), assignment), randomUUID(), NOW));

            Delivery started = taken.apply(taken.startPickup(new StartPickup(
                    randomUUID(), id, taken.version(), command.assignment()), randomUUID(), NOW));
            assertEquals(PICKING_UP, started.status());
            assertFalse(started.awaitsDeparture());
        }
    }

    @Test
    void theAssignmentCannotChangeAfterTheCollectionOrTheEnd() {
        for (String[] steps : new String[][]{{"start", "reach", "collect"},
                {"start", "reach", "collect", "interrupt"}, REFUSED}) {
            Delivery delivery = after(steps);
            assertThrows(InvalidDeliveryStateException.class,
                    () -> delivery.reassign(reassignment(delivery), randomUUID(), NOW));
        }
    }

    @Test
    void theSystemInterruptsADeliveryInProgressOnce() {
        for (String[] steps : new String[][]{{"start"}, {"start", "reach", "collect", "leave"}}) {
            Delivery delivery = after(steps);
            var event = delivery.interrupt(new InterruptDelivery(
                    randomUUID(), id, delivery.version(), assignment), randomUUID(), NOW);
            assertEquals(SYSTEM, event.metadata().actorId());
            Delivery interrupted = delivery.apply(event);
            assertTrue(interrupted.interrupted());
            assertEquals(delivery.status(), interrupted.status());
            assertEquals(assignment, interrupted.assignment());
            assertThrows(InvalidDeliveryStateException.class, () -> interrupted.interrupt(new InterruptDelivery(
                    randomUUID(), id, interrupted.version(), assignment), randomUUID(), NOW));
            assertThrows(InvalidDeliveryStateException.class, () -> delivery.interrupt(new InterruptDelivery(
                    randomUUID(), id, delivery.version(), reassignment(delivery).assignment()), randomUUID(), NOW));
        }
        assertThrows(InvalidDeliveryStateException.class, () -> after().interrupt(new InterruptDelivery(
                randomUUID(), id, 2, assignment), randomUUID(), NOW));
    }
}

package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CollectParcel;
import com.logiflow.delivery.domain.command.CompleteDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.command.FailAttempt;
import com.logiflow.delivery.domain.command.InterruptDelivery;
import com.logiflow.delivery.domain.command.ReachDropOff;
import com.logiflow.delivery.domain.command.ReachPickup;
import com.logiflow.delivery.domain.command.ReassignDelivery;
import com.logiflow.delivery.domain.command.ResumeDelivery;
import com.logiflow.delivery.domain.command.StartDropOff;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.command.VerifyRecipient;
import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryDropOffReached;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryExecutionEvent;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryInterrupted;
import com.logiflow.delivery.domain.event.DeliveryPickupReached;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryRecipientVerified;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.exception.delivery.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.enums.ExecutionStep;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class Delivery {

    // Internal assignment commands do not accept an actor from the client.
    private static final String ASSIGNMENT_ACTOR = "assignment-service";
    // A driver cannot interrupt a delivery or close it as failed.
    private static final String EXECUTION_ACTOR = "execution-service";

    private final UUID id;
    private final String clientId;
    private final String reference;
    private final DeliveryPoint pickup;
    private final DeliveryPoint destination;
    private final Parcel parcel;
    private final UUID quoteId;
    private final Money price;
    private final DeliveryStatus status;
    private final DeliveryAssignment assignment;
    private final CancellationDetails cancellation;
    private final ExecutionStep step;
    private final boolean interrupted;
    // Of the current operation: the pickup, then the drop-off.
    private final int failedAttempts;
    private final int version;
    private final Instant createdAt;
    private final Instant updatedAt;

    private Delivery(
            UUID id,
            String clientId,
            String reference,
            DeliveryPoint pickup,
            DeliveryPoint destination,
            Parcel parcel,
            UUID quoteId,
            Money price,
            DeliveryStatus status,
            DeliveryAssignment assignment,
            CancellationDetails cancellation,
            ExecutionStep step,
            boolean interrupted,
            int failedAttempts,
            int version,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.clientId = clientId;
        this.reference = reference;
        this.pickup = pickup;
        this.destination = destination;
        this.parcel = parcel;
        this.quoteId = quoteId;
        this.price = price;
        this.status = status;
        this.assignment = assignment;
        this.cancellation = cancellation;
        this.step = step;
        this.interrupted = interrupted;
        this.failedAttempts = failedAttempts;
        this.version = version;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    // ==================================================
    // COMMAND DECISIONS
    // ==================================================

    // Validate input before a delivery exists, without consulting the system clock.
    public static void validateOrder(DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel) {
        if (parcel == null) {
            throw new IllegalArgumentException("Complete parcel details are required");
        }
        if (availableTime(pickup, destination).isNegative()) {
            throw new IllegalArgumentException("Destination closes before pickup can start");
        }
    }

    public static boolean canArriveInTime(
            DeliveryPoint pickup, DeliveryPoint destination, Duration travelTime
    ) {
        if (travelTime == null || travelTime.isNegative()) {
            throw new IllegalArgumentException("Travel time must be nonnegative");
        }
        return travelTime.compareTo(availableTime(pickup, destination)) <= 0;
    }

    private static Duration availableTime(DeliveryPoint pickup, DeliveryPoint destination) {
        if (pickup == null || destination == null) {
            throw new IllegalArgumentException("Both delivery points are required");
        }
        return Duration.between(pickup.timeWindow().startAt(), destination.timeWindow().endAt());
    }

    private static void validateConfirmedPoints(
            DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        validateOrder(pickup, destination, parcel);
        if (!pickup.address().hasCoordinates() || !destination.address().hasCoordinates()) {
            throw new IllegalArgumentException("Both delivery points require coordinates");
        }
    }

    public static DeliveryCreated create(
            CreateDelivery command,
            UUID deliveryId,
            String reference,
            Money price,
            UUID eventId,
            Instant occurredAt
    ) {

        Objects.requireNonNull(command, "command");

        validateConfirmedPoints(command.pickup(), command.destination(), command.parcel());

        EventMetadata metadata = new EventMetadata(
                eventId,
                deliveryId,
                1,
                EventMetadata.SCHEMA_VERSION,
                occurredAt,
                command.actorId(),
                command.commandId()
        );

        return new DeliveryCreated(
                metadata,
                command.actorId(),
                reference,
                command.pickup(),
                command.destination(),
                command.parcel(),
                command.quoteId(),
                price
        );
    }

    public DeliveryAssigned assign(AssignDelivery command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireRequested();
        return new DeliveryAssigned(
                nextMetadata(eventId, occurredAt, ASSIGNMENT_ACTOR, command.commandId()),
                command.assignment()
        );
    }

    public DeliveryReassigned reassign(ReassignDelivery command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireReassignable();
        if (assignment.equals(command.assignment())) {
            throw new InvalidDeliveryStateException("The delivery already has this assignment");
        }
        // The previous driver and route come from the current aggregate, never the caller.
        return new DeliveryReassigned(
                nextMetadata(eventId, occurredAt, ASSIGNMENT_ACTOR, command.commandId()),
                assignment,
                command.assignment()
        );
    }

    // Competes with a cancellation for the same version: the first one saved wins.
    public DeliveryPickupStarted startPickup(StartPickup command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireAssignedTo(command.assignment());
        return new DeliveryPickupStarted(
                nextMetadata(eventId, occurredAt, assignment.driverId().toString(), command.commandId()),
                assignment
        );
    }

    // The parcel is not collected yet: the status stays PICKING_UP.
    public DeliveryPickupReached reachPickup(ReachPickup command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireStep(ExecutionStep.PICKUP_STARTED);
        requireDriver(command.driverId());
        return new DeliveryPickupReached(
                nextMetadata(eventId, occurredAt, assignment.driverId().toString(), command.commandId()),
                assignment
        );
    }

    public DeliveryCollected collect(CollectParcel command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireStep(ExecutionStep.PICKUP_REACHED);
        requireDriver(command.driverId());
        return new DeliveryCollected(
                nextMetadata(eventId, occurredAt, assignment.driverId().toString(), command.commandId()),
                assignment
        );
    }

    public DeliveryDropOffStarted startDropOff(StartDropOff command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireStep(ExecutionStep.COLLECTED);
        requireAttemptLeft();
        requireDriver(command.assignment().driverId());
        return new DeliveryDropOffStarted(
                nextMetadata(eventId, occurredAt, assignment.driverId().toString(), command.commandId()),
                assignment
        );
    }

    public DeliveryDropOffReached reachDropOff(ReachDropOff command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireStep(ExecutionStep.DROP_OFF_STARTED);
        requireDriver(command.driverId());
        return new DeliveryDropOffReached(
                nextMetadata(eventId, occurredAt, assignment.driverId().toString(), command.commandId()),
                assignment
        );
    }

    public DeliveryRecipientVerified verifyRecipient(VerifyRecipient command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireStep(ExecutionStep.DROP_OFF_REACHED);
        requireDriver(command.driverId());
        return new DeliveryRecipientVerified(
                nextMetadata(eventId, occurredAt, assignment.driverId().toString(), command.commandId()),
                assignment
        );
    }

    public DeliveryCompleted complete(CompleteDelivery command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireStep(ExecutionStep.RECIPIENT_VERIFIED);
        requireDriver(command.driverId());
        return new DeliveryCompleted(
                nextMetadata(eventId, occurredAt, assignment.driverId().toString(), command.commandId()),
                assignment
        );
    }

    // The driver keeps the delivery, and the parcel once collected, until another one takes over.
    public DeliveryInterrupted interrupt(InterruptDelivery command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireStarted();
        if (!command.assignment().equals(assignment)) {
            throw new InvalidDeliveryStateException("The delivery does not have this assignment");
        }
        return new DeliveryInterrupted(
                nextMetadata(eventId, occurredAt, EXECUTION_ACTOR, command.commandId()),
                assignment
        );
    }

    // Both drivers have confirmed the transfer: the parcel is already with the new one.
    public DeliveryResumed resume(ResumeDelivery command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireResumable(command.previousAssignment());
        return new DeliveryResumed(
                nextMetadata(eventId, occurredAt, EXECUTION_ACTOR, command.commandId()),
                assignment, command.assignment(), command.estimatedArrivalAt()
        );
    }

    // The report of an absence closes the attempt, never the delivery.
    public DeliveryAttemptFailed failAttempt(FailAttempt command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireVersion(command.expectedVersion());
        requireArrivedFor(command.operation());
        if (!command.assignment().equals(assignment)) {
            throw new InvalidDeliveryStateException("The delivery does not have this assignment");
        }
        return new DeliveryAttemptFailed(
                nextMetadata(eventId, occurredAt, EXECUTION_ACTOR, command.commandId()),
                assignment, command.operation(), failedAttempts + 1
        );
    }

    public DeliveryCancelled cancel(CancelDelivery command, UUID eventId, Instant occurredAt) {
        Objects.requireNonNull(command, "command");
        requireTarget(command.deliveryId());
        requireOwner(command.actorId());
        requireVersion(command.expectedVersion());
        requireCancellable();
        return new DeliveryCancelled(
                nextMetadata(eventId, occurredAt, command.actorId(), command.commandId()),
                command.cancellation()
        );
    }

    private EventMetadata nextMetadata(UUID eventId, Instant occurredAt, String actorId, UUID commandId) {
        return new EventMetadata(
                eventId, id, Math.incrementExact(version), EventMetadata.SCHEMA_VERSION,
                occurredAt, actorId, commandId
        );
    }

    private void requireTarget(UUID deliveryId) {
        if (!id.equals(deliveryId)) {
            throw new IllegalArgumentException("Command targets another delivery");
        }
    }

    private void requireVersion(int expectedVersion) {
        if (version != expectedVersion) {
            throw new DeliveryVersionConflictException(expectedVersion, version);
        }
    }

    private void requireOwner(String actorId) {
        if (!clientId.equals(actorId)) {
            throw new DeliveryOwnershipException();
        }
    }

    private void requireRequested() {
        if (status != DeliveryStatus.REQUESTED) {
            throw new InvalidDeliveryStateException("Only requested deliveries can be assigned");
        }
    }

    // Once collected, the parcel must first change hands: see resume.
    private void requireReassignable() {
        if (status != DeliveryStatus.SCHEDULED && status != DeliveryStatus.PICKING_UP) {
            throw new InvalidDeliveryStateException("Only deliveries not collected yet can be reassigned");
        }
    }

    private void requireResumable(DeliveryAssignment previous) {
        if (status != DeliveryStatus.IN_TRANSIT || !interrupted) {
            throw new InvalidDeliveryStateException("Only an interrupted transport can resume");
        }
        if (!previous.equals(assignment)) {
            throw new InvalidDeliveryStateException("The delivery does not have this assignment");
        }
    }

    private void requireStarted() {
        if (step == null || interrupted) {
            throw new InvalidDeliveryStateException("Only a delivery in progress can be interrupted");
        }
    }

    private void requireArrivedFor(DeliveryOperation operation) {
        if (!hasArrivedFor(operation)) {
            throw new InvalidDeliveryStateException("The driver is not waiting for this operation");
        }
    }

    private void requireAttemptLeft() {
        if (attemptsExhausted()) {
            throw new InvalidDeliveryStateException("No attempt is left for this operation");
        }
    }

    private void requireDriver(UUID driverId) {
        if (!assignment.driverId().equals(driverId)) {
            throw new InvalidDeliveryStateException("Only the assigned driver can execute this step");
        }
    }

    // A pickup taken over by another driver stays PICKING_UP, without any step yet.
    private void requireAssignedTo(DeliveryAssignment expected) {
        if (!awaitsDeparture() || !expected.equals(assignment)) {
            throw new InvalidDeliveryStateException("Only the assigned driver can start a waiting pickup");
        }
        requireAttemptLeft();
    }

    private void requireCancellable() {
        if (status != DeliveryStatus.REQUESTED && status != DeliveryStatus.SCHEDULED) {
            throw new InvalidDeliveryStateException("Only requested or scheduled deliveries can be cancelled");
        }
    }

    // ==================================================
    // EVENT APPLICATION
    // ==================================================

    public static Delivery from(DeliveryCreated event) {

        Objects.requireNonNull(event, "event");

        validateConfirmedPoints(event.pickup(), event.destination(), event.parcel());
        EventMetadata metadata = event.metadata();

        if (metadata.aggregateVersion() != 1) {
            throw new IllegalArgumentException(
                    "Creation event must have version 1"
            );
        }

        if (!event.clientId().equals(metadata.actorId())) {
            throw new IllegalArgumentException(
                    "Creation actor must match the client"
            );
        }

        return new Delivery(
                metadata.deliveryId(),
                event.clientId(),
                event.reference(),
                event.pickup(),
                event.destination(),
                event.parcel(),
                event.quoteId(),
                event.price(),
                DeliveryStatus.REQUESTED,
                null,
                null,
                null,
                false,
                0,
                metadata.aggregateVersion(),
                metadata.occurredAt(),
                metadata.occurredAt()
        );
    }

    public Delivery apply(DeliveryEvent event) {

        Objects.requireNonNull(event, "event");

        EventMetadata metadata = event.metadata();

        if (!id.equals(metadata.deliveryId())) {
            throw new IllegalArgumentException(
                    "Event belongs to another delivery"
            );
        }

        if (metadata.aggregateVersion() != version + 1) {
            throw new IllegalArgumentException(
                    "Unexpected aggregate version"
            );
        }

        if (event instanceof DeliveryAssigned assigned) {
            requireRequested();
            return assigned(metadata, DeliveryStatus.SCHEDULED, assigned.assignment());
        }

        if (event instanceof DeliveryReassigned reassigned) {
            requireReassignable();
            if (!assignment.equals(reassigned.previousAssignment())) {
                throw new InvalidDeliveryStateException("Previous assignment does not match delivery history");
            }
            // A pickup already engaged stays PICKING_UP: the client cannot cancel again.
            return assigned(metadata, status, reassigned.assignment());
        }

        if (event instanceof DeliveryResumed resumed) {
            requireResumable(resumed.previousAssignment());
            if (!EXECUTION_ACTOR.equals(metadata.actorId())) {
                throw new IllegalArgumentException("Unexpected execution actor");
            }
            // The new driver leaves for the drop-off again. The failed attempts stay counted.
            return next(metadata, status, resumed.assignment(), null, ExecutionStep.COLLECTED, false);
        }

        if (event instanceof DeliveryExecutionEvent execution) {
            return execute(execution);
        }

        if (event instanceof DeliveryCancelled cancelled) {
            requireCancellable();
            requireOwner(metadata.actorId());
            // The event stream retains prior assignments. A cancelled delivery has no active route.
            return next(metadata, DeliveryStatus.CANCELLED, null, cancelled.cancellation(), null, false);
        }

        throw new InvalidDeliveryStateException("Delivery has already been created");
    }

    private Delivery assigned(
            EventMetadata metadata, DeliveryStatus nextStatus, DeliveryAssignment nextAssignment
    ) {
        if (!ASSIGNMENT_ACTOR.equals(metadata.actorId())) {
            throw new IllegalArgumentException("Unexpected assignment actor");
        }
        return next(metadata, nextStatus, nextAssignment, null, null, false);
    }

    // Each step accepts only the step before it, so none can be skipped or repeated.
    private Delivery execute(DeliveryExecutionEvent event) {
        EventMetadata metadata = event.metadata();
        if (!event.assignment().equals(assignment)) {
            throw new InvalidDeliveryStateException("The delivery does not have this assignment");
        }
        boolean systemDecision = event instanceof DeliveryInterrupted || event instanceof DeliveryFailed
                || event instanceof DeliveryAttemptFailed;
        String actor = systemDecision ? EXECUTION_ACTOR : assignment.driverId().toString();
        if (!actor.equals(metadata.actorId())) {
            throw new IllegalArgumentException("Unexpected execution actor");
        }

        if (event instanceof DeliveryPickupStarted) {
            requireAssignedTo(event.assignment());
            return executing(metadata, DeliveryStatus.PICKING_UP, ExecutionStep.PICKUP_STARTED);
        }
        if (event instanceof DeliveryPickupReached) {
            requireStep(ExecutionStep.PICKUP_STARTED);
            return executing(metadata, DeliveryStatus.PICKING_UP, ExecutionStep.PICKUP_REACHED);
        }
        if (event instanceof DeliveryCollected) {
            requireStep(ExecutionStep.PICKUP_REACHED);
            // The drop-off has its own attempts.
            return next(metadata, DeliveryStatus.IN_TRANSIT, assignment, null, ExecutionStep.COLLECTED, false, 0);
        }
        if (event instanceof DeliveryDropOffStarted) {
            requireStep(ExecutionStep.COLLECTED);
            requireAttemptLeft();
            return executing(metadata, DeliveryStatus.IN_TRANSIT, ExecutionStep.DROP_OFF_STARTED);
        }
        if (event instanceof DeliveryDropOffReached) {
            requireStep(ExecutionStep.DROP_OFF_STARTED);
            return executing(metadata, DeliveryStatus.IN_TRANSIT, ExecutionStep.DROP_OFF_REACHED);
        }
        if (event instanceof DeliveryRecipientVerified) {
            requireStep(ExecutionStep.DROP_OFF_REACHED);
            return executing(metadata, DeliveryStatus.IN_TRANSIT, ExecutionStep.RECIPIENT_VERIFIED);
        }
        if (event instanceof DeliveryCompleted) {
            requireStep(ExecutionStep.RECIPIENT_VERIFIED);
            return next(metadata, DeliveryStatus.DELIVERED, null, null, null, false);
        }
        if (event instanceof DeliveryInterrupted) {
            requireStarted();
            // The status and the driver in charge stay the same during the interruption.
            return next(metadata, status, assignment, null, step, true);
        }
        if (event instanceof DeliveryAttemptFailed failed) {
            requireArrivedFor(failed.operation());
            if (failed.attempt() != failedAttempts + 1) {
                throw new InvalidDeliveryStateException("Unexpected attempt number");
            }
            // The same driver leaves again: the operation goes back to its start.
            return next(metadata, status, assignment, null,
                    failed.operation() == DeliveryOperation.PICKUP ? null : ExecutionStep.COLLECTED,
                    false, failed.attempt());
        }
        // Once collected, the parcel must first be returned. That step comes with the returns (SDA-197).
        if (status != DeliveryStatus.PICKING_UP) {
            throw new InvalidDeliveryStateException("Only a delivery being picked up can fail");
        }
        return next(metadata, DeliveryStatus.FAILED, null, null, null, false);
    }

    private void requireStep(ExecutionStep expected) {
        if (step == null || step != expected || interrupted) {
            throw new InvalidDeliveryStateException("This step does not follow the current one");
        }
    }

    private Delivery executing(EventMetadata metadata, DeliveryStatus nextStatus, ExecutionStep nextStep) {
        return next(metadata, nextStatus, assignment, null, nextStep, false);
    }

    private Delivery next(
            EventMetadata metadata, DeliveryStatus nextStatus, DeliveryAssignment nextAssignment,
            CancellationDetails nextCancellation, ExecutionStep nextStep, boolean nextInterrupted
    ) {
        return next(metadata, nextStatus, nextAssignment, nextCancellation, nextStep, nextInterrupted,
                failedAttempts);
    }

    private Delivery next(
            EventMetadata metadata, DeliveryStatus nextStatus, DeliveryAssignment nextAssignment,
            CancellationDetails nextCancellation, ExecutionStep nextStep, boolean nextInterrupted,
            int nextFailedAttempts
    ) {
        return new Delivery(
                id, clientId, reference, pickup, destination, parcel, quoteId, price,
                nextStatus, nextAssignment, nextCancellation, nextStep, nextInterrupted, nextFailedAttempts,
                metadata.aggregateVersion(), createdAt, metadata.occurredAt()
        );
    }

    // ==================================================
    // EVENT REPLAY
    // ==================================================

    public static Delivery rehydrate(
            List<? extends DeliveryEvent> events
    ) {

        Objects.requireNonNull(events, "events");

        if (events.isEmpty()) {
            throw new IllegalArgumentException(
                    "Delivery history cannot be empty"
            );
        }

        if (!(events.get(0) instanceof DeliveryCreated created)) {
            throw new IllegalArgumentException(
                    "First event must be DeliveryCreated"
            );
        }

        Delivery delivery = from(created);

        Set<UUID> eventIds = new HashSet<>();
        eventIds.add(created.metadata().eventId());

        for (int i = 1; i < events.size(); i++) {

            DeliveryEvent event = events.get(i);

            Objects.requireNonNull(event, "event");

            if (!eventIds.add(event.metadata().eventId())) {
                throw new IllegalArgumentException(
                        "Duplicate event in delivery history"
                );
            }

            delivery = delivery.apply(event);
        }

        return delivery;
    }

    // ==================================================
    // READ-ONLY ACCESSORS
    // ==================================================

    public UUID id() {
        return id;
    }

    public String clientId() {
        return clientId;
    }

    public String reference() {
        return reference;
    }

    public DeliveryPoint pickup() {
        return pickup;
    }

    public DeliveryPoint destination() {
        return destination;
    }

    public Parcel parcel() {
        return parcel;
    }

    public UUID quoteId() {
        return quoteId;
    }

    public Money price() {
        return price;
    }

    public DeliveryStatus status() {
        return status;
    }

    // Present from the assignment until the delivery ends.
    public DeliveryAssignment assignment() {
        return assignment;
    }

    // Null until the delivery is cancelled.
    public CancellationDetails cancellation() {
        return cancellation;
    }

    // Null before the departure of the driver in charge and once the delivery has ended.
    public ExecutionStep step() {
        return step;
    }

    // The driver in charge has not left for the pickup.
    public boolean awaitsDeparture() {
        return assignment != null && step == null;
    }

    public boolean interrupted() {
        return interrupted;
    }

    // The driver is waiting for the sender or the recipient. A verified recipient may
    // still leave before the handover.
    public boolean hasArrivedFor(DeliveryOperation operation) {
        if (interrupted) {
            return false;
        }
        return operation == DeliveryOperation.PICKUP ? step == ExecutionStep.PICKUP_REACHED
                : step == ExecutionStep.DROP_OFF_REACHED || step == ExecutionStep.RECIPIENT_VERIFIED;
    }

    public int failedAttempts() {
        return failedAttempts;
    }

    public boolean attemptsExhausted() {
        return failedAttempts >= DeliveryAttemptFailed.MAX_ATTEMPTS;
    }

    public int version() {
        return version;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}

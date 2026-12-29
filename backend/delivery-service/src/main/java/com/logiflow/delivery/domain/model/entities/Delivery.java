package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.command.ReassignDelivery;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.exception.delivery.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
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
        requireScheduled();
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

    private void requireScheduled() {
        if (status != DeliveryStatus.SCHEDULED || assignment == null) {
            throw new InvalidDeliveryStateException("Only scheduled deliveries can be reassigned");
        }
    }

    private void requireAssignedTo(DeliveryAssignment expected) {
        if (status != DeliveryStatus.SCHEDULED || !expected.equals(assignment)) {
            throw new InvalidDeliveryStateException("Only the assigned driver can start a scheduled pickup");
        }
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
            return scheduled(metadata, assigned.assignment());
        }

        if (event instanceof DeliveryReassigned reassigned) {
            requireScheduled();
            if (!assignment.equals(reassigned.previousAssignment())) {
                throw new InvalidDeliveryStateException("Previous assignment does not match delivery history");
            }
            return scheduled(metadata, reassigned.assignment());
        }

        if (event instanceof DeliveryPickupStarted started) {
            requireAssignedTo(started.assignment());
            if (!assignment.driverId().toString().equals(metadata.actorId())) {
                throw new IllegalArgumentException("Unexpected pickup actor");
            }
            return new Delivery(
                    id, clientId, reference, pickup, destination, parcel, quoteId, price,
                    DeliveryStatus.PICKING_UP, assignment, null,
                    metadata.aggregateVersion(), createdAt, metadata.occurredAt()
            );
        }

        if (event instanceof DeliveryCancelled cancelled) {
            requireCancellable();
            requireOwner(metadata.actorId());
            // The event stream retains prior assignments. A cancelled delivery has no active route.
            return new Delivery(
                    id, clientId, reference, pickup, destination, parcel, quoteId, price,
                    DeliveryStatus.CANCELLED, null, cancelled.cancellation(),
                    metadata.aggregateVersion(), createdAt, metadata.occurredAt()
            );
        }

        throw new InvalidDeliveryStateException("Delivery has already been created");
    }

    private Delivery scheduled(EventMetadata metadata, DeliveryAssignment nextAssignment) {
        if (!ASSIGNMENT_ACTOR.equals(metadata.actorId())) {
            throw new IllegalArgumentException("Unexpected assignment actor");
        }
        return new Delivery(
                id, clientId, reference, pickup, destination, parcel, quoteId, price,
                DeliveryStatus.SCHEDULED, nextAssignment, null,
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

    // Present only while scheduled or picking up.
    public DeliveryAssignment assignment() {
        return assignment;
    }

    // Null until the delivery is cancelled.
    public CancellationDetails cancellation() {
        return cancellation;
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

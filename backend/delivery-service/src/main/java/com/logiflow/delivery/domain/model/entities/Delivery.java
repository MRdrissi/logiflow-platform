package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.exception.delivery.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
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

    private final UUID id;
    private final String clientId;
    private final String reference;
    private final DeliveryPoint pickup;
    private final DeliveryPoint destination;
    private final Parcel parcel;
    private final UUID quoteId;
    private final Money price;
    private final DeliveryStatus status;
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

    public DeliveryCancelled cancel(
            CancelDelivery command,
            UUID eventId,
            Instant occurredAt
    ) {

        Objects.requireNonNull(command, "command");

        if (!id.equals(command.deliveryId())) {
            throw new IllegalArgumentException(
                    "Command targets another delivery"
            );
        }

        if (!clientId.equals(command.actorId())) {
            throw new DeliveryOwnershipException();
        }

        if (version != command.expectedVersion()) {
            throw new DeliveryVersionConflictException(
                    command.expectedVersion(),
                    version
            );
        }

        if (status != DeliveryStatus.REQUESTED) {
            throw new InvalidDeliveryStateException(
                    "Only requested deliveries can be cancelled"
            );
        }

        EventMetadata metadata = new EventMetadata(
                eventId,
                id,
                version + 1,
                EventMetadata.SCHEMA_VERSION,
                occurredAt,
                command.actorId(),
                command.commandId()
        );

        return new DeliveryCancelled(metadata, command.cancellation());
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

        if (event instanceof DeliveryCancelled cancelled) {

            if (status != DeliveryStatus.REQUESTED) {
                throw new InvalidDeliveryStateException(
                        "Invalid cancellation event"
                );
            }

            if (!clientId.equals(metadata.actorId())) {
                throw new DeliveryOwnershipException();
            }

            return new Delivery(
                    id,
                    clientId,
                    reference,
                    pickup,
                    destination,
                    parcel,
                    quoteId,
                    price,
                    DeliveryStatus.CANCELLED,
                    cancelled.cancellation(),
                    metadata.aggregateVersion(),
                    createdAt,
                    metadata.occurredAt()
            );
        }

        throw new InvalidDeliveryStateException(
                "Delivery has already been created"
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

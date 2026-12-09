package com.logiflow.delivery.domain.model;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.EventMetadata;
import com.logiflow.delivery.domain.exception.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.exception.InvalidDeliveryStateException;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class Delivery {

    private static final int EVENT_SCHEMA_VERSION = 1;

    private final UUID id;
    private final String clientId;
    private final Address pickupAddress;
    private final Address destinationAddress;
    private final Parcel parcel;
    private final String instructions;
    private final DeliveryStatus status;
    private final int version;
    private final Instant createdAt;
    private final Instant updatedAt;

    private Delivery(
            UUID id,
            String clientId,
            Address pickupAddress,
            Address destinationAddress,
            Parcel parcel,
            String instructions,
            DeliveryStatus status,
            int version,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.clientId = clientId;
        this.pickupAddress = pickupAddress;
        this.destinationAddress = destinationAddress;
        this.parcel = parcel;
        this.instructions = instructions;
        this.status = status;
        this.version = version;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    // ==================================================
    // COMMAND DECISIONS
    // ==================================================

    public static DeliveryCreated create(
            CreateDelivery command,
            UUID deliveryId,
            UUID eventId,
            Instant occurredAt
    ) {

        Objects.requireNonNull(command, "command");

        EventMetadata metadata = new EventMetadata(
                eventId,
                deliveryId,
                1,
                EVENT_SCHEMA_VERSION,
                occurredAt,
                command.actorId(),
                command.commandId()
        );

        return new DeliveryCreated(
                metadata,
                command.actorId(),
                command.pickupAddress(),
                command.destinationAddress(),
                command.parcel(),
                command.instructions()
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
                EVENT_SCHEMA_VERSION,
                occurredAt,
                command.actorId(),
                command.commandId()
        );

        return new DeliveryCancelled(metadata);
    }

    // ==================================================
    // EVENT APPLICATION
    // ==================================================

    public static Delivery from(DeliveryCreated event) {

        Objects.requireNonNull(event, "event");

        EventMetadata metadata = event.metadata();

        validateSchemaVersion(metadata);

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
                event.pickupAddress(),
                event.destinationAddress(),
                event.parcel(),
                event.instructions(),
                DeliveryStatus.REQUESTED,
                metadata.aggregateVersion(),
                metadata.occurredAt(),
                metadata.occurredAt()
        );
    }

    public Delivery apply(DeliveryEvent event) {

        Objects.requireNonNull(event, "event");

        EventMetadata metadata = event.metadata();

        validateSchemaVersion(metadata);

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

        if (event instanceof DeliveryCancelled) {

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
                    pickupAddress,
                    destinationAddress,
                    parcel,
                    instructions,
                    DeliveryStatus.CANCELLED,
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

    private static void validateSchemaVersion(
            EventMetadata metadata
    ) {

        if (metadata.eventSchemaVersion() != EVENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported event schema version: "
                            + metadata.eventSchemaVersion()
            );
        }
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

    public Address pickupAddress() {
        return pickupAddress;
    }

    public Address destinationAddress() {
        return destinationAddress;
    }

    public Parcel parcel() {
        return parcel;
    }

    public String instructions() {
        return instructions;
    }

    public DeliveryStatus status() {
        return status;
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
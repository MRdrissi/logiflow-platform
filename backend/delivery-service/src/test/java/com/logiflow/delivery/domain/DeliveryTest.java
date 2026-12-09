package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.EventMetadata;
import com.logiflow.delivery.domain.exception.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.exception.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.Address;
import com.logiflow.delivery.domain.model.Delivery;
import com.logiflow.delivery.domain.model.DeliveryStatus;
import com.logiflow.delivery.domain.model.Parcel;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryTest {

    private static final UUID DELIVERY_ID = UUID.randomUUID();

    private static final String CLIENT_ID = "client-001";

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-09T10:00:00Z");

    private static final Instant CANCELLED_AT =
            Instant.parse("2026-12-09T10:15:00Z");

    private static final Address PICKUP_ADDRESS =
            new Address(
                    "Avenue Mohammed V",
                    "Rabat",
                    "10000",
                    "MA"
            );

    private static final Address DESTINATION_ADDRESS =
            new Address(
                    "Avenue Hassan II",
                    "Sale",
                    "11000",
                    "MA"
            );

    private static final Parcel PARCEL =
            new Parcel(
                    "Documents",
                    new BigDecimal("0.500")
            );

    private CreateDelivery createCommand() {

        return new CreateDelivery(
                UUID.randomUUID(),
                CLIENT_ID,
                PICKUP_ADDRESS,
                DESTINATION_ADDRESS,
                PARCEL,
                "Call before arrival"
        );
    }

    private DeliveryCreated createdEvent() {

        return Delivery.create(
                createCommand(),
                DELIVERY_ID,
                UUID.randomUUID(),
                CREATED_AT
        );
    }

    private Delivery requestedDelivery() {
        return Delivery.from(createdEvent());
    }

    private CancelDelivery cancelCommand(
            String actorId,
            int expectedVersion
    ) {

        return new CancelDelivery(
                UUID.randomUUID(),
                DELIVERY_ID,
                actorId,
                expectedVersion
        );
    }

    @Test
    void shouldProduceDeliveryCreatedEvent() {

        CreateDelivery command = createCommand();
        UUID eventId = UUID.randomUUID();

        DeliveryCreated event = Delivery.create(
                command,
                DELIVERY_ID,
                eventId,
                CREATED_AT
        );

        assertEquals("DeliveryCreated", event.eventType());
        assertEquals(eventId, event.metadata().eventId());
        assertEquals(DELIVERY_ID, event.metadata().deliveryId());
        assertEquals(command.commandId(), event.metadata().commandId());
        assertEquals(1, event.metadata().aggregateVersion());
        assertEquals(1, event.metadata().eventSchemaVersion());
        assertEquals(CLIENT_ID, event.clientId());
        assertEquals(CLIENT_ID, event.metadata().actorId());
    }

    @Test
    void shouldApplyDeliveryCreatedEvent() {

        Delivery delivery = requestedDelivery();

        assertEquals(DELIVERY_ID, delivery.id());
        assertEquals(CLIENT_ID, delivery.clientId());
        assertEquals(PICKUP_ADDRESS, delivery.pickupAddress());
        assertEquals(DESTINATION_ADDRESS, delivery.destinationAddress());
        assertEquals(PARCEL, delivery.parcel());
        assertEquals("Call before arrival", delivery.instructions());

        assertEquals(DeliveryStatus.REQUESTED, delivery.status());
        assertEquals(1, delivery.version());
        assertEquals(CREATED_AT, delivery.createdAt());
        assertEquals(CREATED_AT, delivery.updatedAt());
    }

    @Test
    void shouldProduceDeliveryCancelledEvent() {

        Delivery delivery = requestedDelivery();
        CancelDelivery command = cancelCommand(CLIENT_ID, 1);

        DeliveryCancelled event = delivery.cancel(
                command,
                UUID.randomUUID(),
                CANCELLED_AT
        );

        assertEquals("DeliveryCancelled", event.eventType());
        assertEquals(DELIVERY_ID, event.metadata().deliveryId());
        assertEquals(2, event.metadata().aggregateVersion());
        assertEquals(1, event.metadata().eventSchemaVersion());
        assertEquals(command.commandId(), event.metadata().commandId());
        assertEquals(CLIENT_ID, event.metadata().actorId());
        assertEquals(CANCELLED_AT, event.metadata().occurredAt());

        assertEquals(DeliveryStatus.REQUESTED, delivery.status());
        assertEquals(1, delivery.version());
    }

    @Test
    void shouldApplyDeliveryCancelledEvent() {

        Delivery delivery = requestedDelivery();

        DeliveryCancelled event = delivery.cancel(
                cancelCommand(CLIENT_ID, 1),
                UUID.randomUUID(),
                CANCELLED_AT
        );

        Delivery cancelled = delivery.apply(event);

        assertEquals(DeliveryStatus.CANCELLED, cancelled.status());
        assertEquals(2, cancelled.version());
        assertEquals(CREATED_AT, cancelled.createdAt());
        assertEquals(CANCELLED_AT, cancelled.updatedAt());

        assertEquals(delivery.id(), cancelled.id());
        assertEquals(delivery.clientId(), cancelled.clientId());
        assertEquals(delivery.parcel(), cancelled.parcel());

        assertEquals(DeliveryStatus.REQUESTED, delivery.status());
    }

    @Test
    void shouldRejectCancellationByAnotherClient() {

        Delivery delivery = requestedDelivery();

        assertThrows(
                DeliveryOwnershipException.class,
                () -> delivery.cancel(
                        cancelCommand("client-002", 1),
                        UUID.randomUUID(),
                        CANCELLED_AT
                )
        );
    }

    @Test
    void shouldRejectCancellationWithIncorrectVersion() {

        Delivery delivery = requestedDelivery();

        assertThrows(
                DeliveryVersionConflictException.class,
                () -> delivery.cancel(
                        cancelCommand(CLIENT_ID, 2),
                        UUID.randomUUID(),
                        CANCELLED_AT
                )
        );
    }

    @Test
    void shouldRejectCancellationOfCancelledDelivery() {

        Delivery delivery = requestedDelivery();

        DeliveryCancelled event = delivery.cancel(
                cancelCommand(CLIENT_ID, 1),
                UUID.randomUUID(),
                CANCELLED_AT
        );

        Delivery cancelled = delivery.apply(event);

        assertThrows(
                InvalidDeliveryStateException.class,
                () -> cancelled.cancel(
                        cancelCommand(CLIENT_ID, 2),
                        UUID.randomUUID(),
                        CANCELLED_AT
                )
        );
    }

    @Test
    void shouldRehydrateDeliveryFromEvents() {

        DeliveryCreated created = createdEvent();

        Delivery requested = Delivery.from(created);

        DeliveryCancelled cancelled = requested.cancel(
                cancelCommand(CLIENT_ID, 1),
                UUID.randomUUID(),
                CANCELLED_AT
        );

        Delivery reconstructed = Delivery.rehydrate(
                List.of(created, cancelled)
        );

        assertEquals(DELIVERY_ID, reconstructed.id());
        assertEquals(CLIENT_ID, reconstructed.clientId());
        assertEquals(PICKUP_ADDRESS, reconstructed.pickupAddress());
        assertEquals(DESTINATION_ADDRESS, reconstructed.destinationAddress());
        assertEquals(PARCEL, reconstructed.parcel());
        assertEquals("Call before arrival", reconstructed.instructions());

        assertEquals(DeliveryStatus.CANCELLED, reconstructed.status());
        assertEquals(2, reconstructed.version());
        assertEquals(CREATED_AT, reconstructed.createdAt());
        assertEquals(CANCELLED_AT, reconstructed.updatedAt());
    }

    @Test
    void shouldRejectEmptyHistory() {

        assertThrows(
                IllegalArgumentException.class,
                () -> Delivery.rehydrate(List.of())
        );
    }

    @Test
    void shouldRejectHistoryWithoutCreationEvent() {

        Delivery delivery = requestedDelivery();

        DeliveryCancelled cancelled = delivery.cancel(
                cancelCommand(CLIENT_ID, 1),
                UUID.randomUUID(),
                CANCELLED_AT
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> Delivery.rehydrate(List.of(cancelled))
        );
    }

    @Test
    void shouldRejectEventsWithVersionGap() {

        DeliveryCreated created = createdEvent();

        EventMetadata metadata = new EventMetadata(
                UUID.randomUUID(),
                DELIVERY_ID,
                3,
                1,
                CANCELLED_AT,
                CLIENT_ID,
                UUID.randomUUID()
        );

        DeliveryCancelled invalidEvent =
                new DeliveryCancelled(metadata);

        assertThrows(
                IllegalArgumentException.class,
                () -> Delivery.rehydrate(
                        List.of(created, invalidEvent)
                )
        );
    }

    @Test
    void shouldRejectEventsFromAnotherDelivery() {

        DeliveryCreated created = createdEvent();

        EventMetadata metadata = new EventMetadata(
                UUID.randomUUID(),
                UUID.randomUUID(),
                2,
                1,
                CANCELLED_AT,
                CLIENT_ID,
                UUID.randomUUID()
        );

        DeliveryCancelled invalidEvent =
                new DeliveryCancelled(metadata);

        assertThrows(
                IllegalArgumentException.class,
                () -> Delivery.rehydrate(
                        List.of(created, invalidEvent)
                )
        );
    }

    @Test
    void shouldRejectUnsupportedEventSchemaVersion() {

        DeliveryCreated created = createdEvent();

        EventMetadata metadata = new EventMetadata(
                UUID.randomUUID(),
                DELIVERY_ID,
                2,
                2,
                CANCELLED_AT,
                CLIENT_ID,
                UUID.randomUUID()
        );

        DeliveryCancelled invalidEvent =
                new DeliveryCancelled(metadata);

        assertThrows(
                IllegalArgumentException.class,
                () -> Delivery.rehydrate(
                        List.of(created, invalidEvent)
                )
        );
    }

    @Test
    void shouldRejectDuplicateEvent() {

        DeliveryCreated created = createdEvent();

        assertThrows(
                IllegalArgumentException.class,
                () -> Delivery.rehydrate(
                        List.of(created, created)
                )
        );
    }

    @Test
    void shouldRejectSecondCreationEvent() {

        DeliveryCreated created = createdEvent();

        DeliveryCreated secondCreation = new DeliveryCreated(
                new EventMetadata(
                        UUID.randomUUID(),
                        DELIVERY_ID,
                        2,
                        1,
                        CANCELLED_AT,
                        CLIENT_ID,
                        UUID.randomUUID()
                ),
                CLIENT_ID,
                PICKUP_ADDRESS,
                DESTINATION_ADDRESS,
                PARCEL,
                null
        );

        assertThrows(
                InvalidDeliveryStateException.class,
                () -> Delivery.rehydrate(
                        List.of(created, secondCreation)
                )
        );
    }

    @Test
    void shouldRejectInvalidAddress() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Address("", "Rabat", null, "MA")
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Address("Street", "", null, "MA")
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Address("Street", "Rabat", null, "ZZ")
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Address(
                                "a".repeat(256), "Rabat", null, "MA"
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Address(
                                "Street", "a".repeat(101), null, "MA"
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Address(
                                "Street", "Rabat", "a".repeat(21), "MA"
                        )
                )
        );
    }

    @Test
    void shouldRejectInvalidParcel() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Parcel("", BigDecimal.ONE)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Parcel("Documents", BigDecimal.ZERO)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Parcel(
                                "Documents",
                                new BigDecimal("-1")
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Parcel(
                                "Documents",
                                new BigDecimal("0.1234")
                        )
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new Parcel(
                                "a".repeat(256),
                                BigDecimal.ONE
                        )
                )
        );
    }

    @Test
    void shouldRejectInvalidInstructions() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CreateDelivery(
                        UUID.randomUUID(),
                        CLIENT_ID,
                        PICKUP_ADDRESS,
                        DESTINATION_ADDRESS,
                        PARCEL,
                        "a".repeat(501)
                )
        );
    }

    @Test
    void shouldAcceptOptionalFields() {

        Address address = new Address(
                "Avenue Mohammed V",
                "Rabat",
                null,
                "MA"
        );

        CreateDelivery command = new CreateDelivery(
                UUID.randomUUID(),
                CLIENT_ID,
                address,
                DESTINATION_ADDRESS,
                PARCEL,
                null
        );

        Delivery delivery = Delivery.from(
                Delivery.create(
                        command,
                        DELIVERY_ID,
                        UUID.randomUUID(),
                        CREATED_AT
                )
        );

        assertNull(delivery.pickupAddress().postalCode());
        assertNull(delivery.instructions());
    }
}
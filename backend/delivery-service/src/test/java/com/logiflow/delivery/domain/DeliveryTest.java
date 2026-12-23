package com.logiflow.delivery.domain;

import com.logiflow.delivery.DeliveryFixtures;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.EventMetadata;
import com.logiflow.delivery.domain.exception.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.exception.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.Address;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryPoint;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryTest {

    private static final UUID DELIVERY_ID = UUID.randomUUID();

    private static final String CLIENT_ID = "client-001";

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-09T10:00:00Z");

    private static final Instant CANCELLED_AT =
            Instant.parse("2026-12-09T10:15:00Z");

    private CreateDelivery createCommand() {

        return DeliveryFixtures.createCommand(
                UUID.randomUUID(),
                CLIENT_ID,
                PICKUP,
                DESTINATION,
                PARCEL
        );
    }

    private DeliveryCreated createdEvent() {

        return Delivery.create(
                createCommand(),
                DELIVERY_ID,
                REFERENCE,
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
                expectedVersion,
                CANCELLATION
        );
    }

    @Test
    void shouldProduceDeliveryCreatedEvent() {

        CreateDelivery command = createCommand();
        UUID eventId = UUID.randomUUID();

        DeliveryCreated event = Delivery.create(
                command,
                DELIVERY_ID,
                REFERENCE,
                eventId,
                CREATED_AT
        );

        assertEquals("DeliveryCreated", event.eventType());
        assertEquals(eventId, event.metadata().eventId());
        assertEquals(DELIVERY_ID, event.metadata().deliveryId());
        assertEquals(command.commandId(), event.metadata().commandId());
        assertEquals(1, event.metadata().aggregateVersion());
        assertEquals(2, event.metadata().eventSchemaVersion());
        assertEquals(CLIENT_ID, event.clientId());
        assertEquals(CLIENT_ID, event.metadata().actorId());
        assertEquals(REFERENCE, event.reference());
        assertEquals(QUOTE_ID, event.quoteId());
        assertEquals(PRICE, event.price());
    }

    @Test
    void shouldApplyDeliveryCreatedEvent() {

        Delivery delivery = requestedDelivery();

        assertEquals(DELIVERY_ID, delivery.id());
        assertEquals(CLIENT_ID, delivery.clientId());
        assertEquals(PICKUP, delivery.pickup());
        assertEquals(DESTINATION, delivery.destination());
        assertEquals(PARCEL, delivery.parcel());
        assertEquals("Call before arrival", delivery.pickup().instructions());
        assertEquals(REFERENCE, delivery.reference());
        assertEquals(QUOTE_ID, delivery.quoteId());
        assertEquals(PRICE, delivery.price());

        assertEquals(DeliveryStatus.REQUESTED, delivery.status());
        assertNull(delivery.cancellation());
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
        assertEquals(2, event.metadata().eventSchemaVersion());
        assertEquals(command.commandId(), event.metadata().commandId());
        assertEquals(CLIENT_ID, event.metadata().actorId());
        assertEquals(CANCELLED_AT, event.metadata().occurredAt());
        assertEquals(CANCELLATION, event.cancellation());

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
        assertEquals(CANCELLATION, cancelled.cancellation());
        assertEquals(2, cancelled.version());
        assertEquals(CREATED_AT, cancelled.createdAt());
        assertEquals(CANCELLED_AT, cancelled.updatedAt());

        assertEquals(delivery.id(), cancelled.id());
        assertEquals(delivery.clientId(), cancelled.clientId());
        assertEquals(delivery.parcel(), cancelled.parcel());
        assertEquals(delivery.reference(), cancelled.reference());
        assertEquals(delivery.quoteId(), cancelled.quoteId());
        assertEquals(delivery.price(), cancelled.price());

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
        assertEquals(PICKUP, reconstructed.pickup());
        assertEquals(DESTINATION, reconstructed.destination());
        assertEquals(PARCEL, reconstructed.parcel());
        assertEquals("Call before arrival", reconstructed.pickup().instructions());
        assertEquals(REFERENCE, reconstructed.reference());
        assertEquals(QUOTE_ID, reconstructed.quoteId());
        assertEquals(PRICE, reconstructed.price());

        assertEquals(DeliveryStatus.CANCELLED, reconstructed.status());
        assertEquals(CancellationReason.OTHER, reconstructed.cancellation().reason());
        assertEquals("The recipient is unavailable.", reconstructed.cancellation().comment());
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
                2,
                CANCELLED_AT,
                CLIENT_ID,
                UUID.randomUUID()
        );

        DeliveryCancelled invalidEvent =
                new DeliveryCancelled(metadata, CANCELLATION);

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
                2,
                CANCELLED_AT,
                CLIENT_ID,
                UUID.randomUUID()
        );

        DeliveryCancelled invalidEvent =
                new DeliveryCancelled(metadata, CANCELLATION);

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
                        2,
                        CANCELLED_AT,
                        CLIENT_ID,
                        UUID.randomUUID()
                ),
                CLIENT_ID,
                REFERENCE,
                PICKUP,
                DESTINATION,
                PARCEL,
                QUOTE_ID,
                PRICE
        );

        assertThrows(
                InvalidDeliveryStateException.class,
                () -> Delivery.rehydrate(
                        List.of(created, secondCreation)
                )
        );
    }

    @Test
    void shouldAcceptOptionalFields() {
        Delivery delivery = requestedDelivery();
        assertNull(delivery.destination().address().postalCode());
        assertNull(delivery.destination().instructions());
    }

    @Test
    void rejectsDestinationClosingBeforePickupStarts() {
        assertThrows(IllegalArgumentException.class,
                () -> Delivery.validateOrder(DESTINATION, PICKUP, PARCEL));
        CreateDelivery reversed = DeliveryFixtures.createCommand(
                UUID.randomUUID(), CLIENT_ID, DESTINATION, PICKUP, PARCEL);
        assertThrows(IllegalArgumentException.class,
                () -> Delivery.create(reversed, DELIVERY_ID, REFERENCE, UUID.randomUUID(), CREATED_AT));
    }

    @Test
    void allowsWaitingAndArrivalExactlyAtClosingTime() {
        Duration available = Duration.ofMinutes(90);
        assertTrue(Delivery.canArriveInTime(PICKUP, DESTINATION, Duration.ofMinutes(24)));
        assertTrue(Delivery.canArriveInTime(PICKUP, DESTINATION, available));
        assertFalse(Delivery.canArriveInTime(PICKUP, DESTINATION, available.plusNanos(1)));
        assertThrows(IllegalArgumentException.class,
                () -> Delivery.canArriveInTime(PICKUP, DESTINATION, Duration.ofSeconds(-1)));
    }

    @Test
    void allowsUnresolvedInputButRequiresCoordinatesAtCreationAndReplay() {
        DeliveryPoint unresolved = new DeliveryPoint(PICKUP.contact(),
                new Address("Street", "Rabat", null, "MA", null, null),
                PICKUP.timeWindow(), null);
        Delivery.validateOrder(unresolved, DESTINATION, PARCEL);
        CreateDelivery command = DeliveryFixtures.createCommand(
                UUID.randomUUID(), CLIENT_ID, unresolved, DESTINATION, PARCEL);
        assertThrows(IllegalArgumentException.class,
                () -> Delivery.create(command, DELIVERY_ID, REFERENCE, UUID.randomUUID(), CREATED_AT));
        DeliveryCreated incomplete = new DeliveryCreated(createdEvent().metadata(), CLIENT_ID,
                REFERENCE, unresolved, DESTINATION, PARCEL, QUOTE_ID, PRICE);
        assertThrows(IllegalArgumentException.class, () -> Delivery.rehydrate(List.of(incomplete)));
    }

    @Test
    void requiresCancellationDetails() {
        assertThrows(NullPointerException.class, () -> new CancelDelivery(
                UUID.randomUUID(), DELIVERY_ID, CLIENT_ID, 1, null));
        assertThrows(NullPointerException.class, () -> new DeliveryCancelled(
                createdEvent().metadata(), null));
    }

    @Test
    void recordsReasonWithoutComment() {
        Delivery delivery = requestedDelivery();
        CancellationDetails details = new CancellationDetails(CancellationReason.CHANGE_OF_PLANS, null);
        DeliveryCancelled event = delivery.cancel(new CancelDelivery(
                UUID.randomUUID(), DELIVERY_ID, CLIENT_ID, 1, details), UUID.randomUUID(), CANCELLED_AT);

        Delivery cancelled = delivery.apply(event);

        assertEquals(CancellationReason.CHANGE_OF_PLANS, cancelled.cancellation().reason());
        assertNull(cancelled.cancellation().comment());
    }

    @Test
    void requiresConfirmedQuoteAndPrice() {
        assertThrows(NullPointerException.class, () -> new CreateDelivery(
                UUID.randomUUID(), CLIENT_ID, null, PICKUP, DESTINATION, PARCEL, PRICE));
        assertThrows(NullPointerException.class, () -> new CreateDelivery(
                UUID.randomUUID(), CLIENT_ID, QUOTE_ID, PICKUP, DESTINATION, PARCEL, null));
    }

    @Test
    void requiresReferenceAndConfirmedDataInCreationEvent() {
        EventMetadata metadata = createdEvent().metadata();
        assertThrows(IllegalArgumentException.class, () -> Delivery.create(
                createCommand(), DELIVERY_ID, " ", UUID.randomUUID(), CREATED_AT));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryCreated(metadata, CLIENT_ID,
                null, PICKUP, DESTINATION, PARCEL, QUOTE_ID, PRICE));
        assertThrows(NullPointerException.class, () -> new DeliveryCreated(metadata, CLIENT_ID,
                REFERENCE, PICKUP, DESTINATION, PARCEL, null, PRICE));
        assertThrows(NullPointerException.class, () -> new DeliveryCreated(metadata, CLIENT_ID,
                REFERENCE, PICKUP, DESTINATION, PARCEL, QUOTE_ID, null));
    }
}

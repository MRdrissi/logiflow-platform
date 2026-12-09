package com.logiflow.delivery.integration;

import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.EventMetadata;
import com.logiflow.delivery.domain.exception.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.exception.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.Address;
import com.logiflow.delivery.domain.model.Delivery;
import com.logiflow.delivery.domain.model.DeliveryStatus;
import com.logiflow.delivery.domain.model.Parcel;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@Transactional
class JdbcDeliveryEventStoreIT {

    @Autowired
    private DeliveryEventStore eventStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final String CLIENT_ID = "client-001";

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-09T10:00:00.123456789Z");

    private static final Instant CANCELLED_AT =
            Instant.parse("2026-12-09T10:15:00.987654321Z");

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
                    null,
                    "MA"
            );

    private static final Parcel PARCEL =
            new Parcel(
                    "Documents",
                    new BigDecimal("0.500")
            );

    private DeliveryCreated createEvent(UUID deliveryId) {

        CreateDelivery command = new CreateDelivery(
                UUID.randomUUID(),
                CLIENT_ID,
                PICKUP_ADDRESS,
                DESTINATION_ADDRESS,
                PARCEL,
                "Call before arrival"
        );

        return Delivery.create(
                command,
                deliveryId,
                UUID.randomUUID(),
                CREATED_AT
        );
    }

    private DeliveryCancelled cancelEvent(Delivery delivery) {

        CancelDelivery command = new CancelDelivery(
                UUID.randomUUID(),
                delivery.id(),
                CLIENT_ID,
                delivery.version()
        );

        return delivery.cancel(
                command,
                UUID.randomUUID(),
                CANCELLED_AT
        );
    }

    @Test
    void shouldPersistAndLoadCreatedEvent() {

        UUID deliveryId = UUID.randomUUID();

        DeliveryCreated original = createEvent(deliveryId);

        eventStore.append(original);

        List<DeliveryEvent> events =
                eventStore.loadEvents(deliveryId);

        assertEquals(1, events.size());

        DeliveryCreated stored = assertInstanceOf(
                DeliveryCreated.class,
                events.get(0)
        );

        assertEquals(original.metadata(), stored.metadata());
        assertEquals(original.clientId(), stored.clientId());
        assertEquals(original.pickupAddress(), stored.pickupAddress());

        assertEquals(
                original.destinationAddress(),
                stored.destinationAddress()
        );

        assertEquals(
                original.parcel().description(),
                stored.parcel().description()
        );

        assertEquals(
                0,
                original.parcel().weightKg().compareTo(
                        stored.parcel().weightKg()
                )
        );

        assertEquals(
                original.instructions(),
                stored.instructions()
        );

        String eventType = jdbcTemplate.queryForObject(
                """
                SELECT EVENT_TYPE
                FROM DELIVERY_EVENTS
                WHERE EVENT_ID = ?
                """,
                String.class,
                original.metadata().eventId().toString()
        );

        assertEquals(DeliveryCreated.TYPE, eventType);
    }

    @Test
    void shouldReconstructRequestedDelivery() {

        UUID deliveryId = UUID.randomUUID();

        eventStore.append(createEvent(deliveryId));

        Delivery delivery = eventStore.load(deliveryId)
                .orElseThrow();

        assertEquals(deliveryId, delivery.id());
        assertEquals(CLIENT_ID, delivery.clientId());
        assertEquals(PICKUP_ADDRESS, delivery.pickupAddress());

        assertEquals(
                DESTINATION_ADDRESS,
                delivery.destinationAddress()
        );

        assertEquals(DeliveryStatus.REQUESTED, delivery.status());
        assertEquals(1, delivery.version());
        assertEquals(CREATED_AT, delivery.createdAt());
        assertEquals(CREATED_AT, delivery.updatedAt());
    }

    @Test
    void shouldReconstructCancelledDelivery() {

        UUID deliveryId = UUID.randomUUID();

        DeliveryCreated created = createEvent(deliveryId);

        eventStore.append(created);

        Delivery requested = eventStore.load(deliveryId)
                .orElseThrow();

        DeliveryCancelled cancelled = cancelEvent(requested);

        eventStore.append(cancelled);

        List<DeliveryEvent> events =
                eventStore.loadEvents(deliveryId);

        assertEquals(2, events.size());

        assertInstanceOf(
                DeliveryCreated.class,
                events.get(0)
        );

        assertEquals(cancelled, events.get(1));

        assertEquals(
                List.of(1, 2),
                events.stream()
                        .map(event ->
                                event.metadata().aggregateVersion()
                        )
                        .toList()
        );

        Delivery reconstructed = eventStore.load(deliveryId)
                .orElseThrow();

        assertEquals(
                DeliveryStatus.CANCELLED,
                reconstructed.status()
        );

        assertEquals(2, reconstructed.version());
        assertEquals(CREATED_AT, reconstructed.createdAt());
        assertEquals(CANCELLED_AT, reconstructed.updatedAt());

        assertEquals(CLIENT_ID, reconstructed.clientId());
        assertEquals(PICKUP_ADDRESS, reconstructed.pickupAddress());

        assertEquals(
                DESTINATION_ADDRESS,
                reconstructed.destinationAddress()
        );
    }

    @Test
    void shouldReturnEmptyForUnknownDelivery() {

        UUID deliveryId = UUID.randomUUID();

        assertTrue(
                eventStore.loadEvents(deliveryId).isEmpty()
        );

        assertTrue(
                eventStore.load(deliveryId).isEmpty()
        );
    }

    @Test
    void shouldKeepDeliveryHistoriesSeparated() {

        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();

        eventStore.append(createEvent(firstId));
        eventStore.append(createEvent(secondId));

        Delivery first = eventStore.load(firstId)
                .orElseThrow();

        eventStore.append(cancelEvent(first));

        assertEquals(
                2, eventStore.loadEvents(firstId).size()
        );

        assertEquals(
                1, eventStore.loadEvents(secondId).size()
        );

        assertEquals(
                DeliveryStatus.CANCELLED,
                eventStore.load(firstId).orElseThrow().status()
        );

        assertEquals(
                DeliveryStatus.REQUESTED,
                eventStore.load(secondId).orElseThrow().status()
        );
    }

    @Test
    void shouldRejectAggregateVersionGap() {

        UUID deliveryId = UUID.randomUUID();

        eventStore.append(createEvent(deliveryId));

        DeliveryCancelled invalid = new DeliveryCancelled(
                new EventMetadata(
                        UUID.randomUUID(),
                        deliveryId,
                        3,
                        1,
                        CANCELLED_AT,
                        CLIENT_ID,
                        UUID.randomUUID()
                )
        );

        assertThrows(
                DeliveryVersionConflictException.class,
                () -> eventStore.append(invalid)
        );

        assertEquals(
                1, eventStore.loadEvents(deliveryId).size()
        );
    }

    @Test
    void shouldRejectStaleEvent() {

        UUID deliveryId = UUID.randomUUID();

        eventStore.append(createEvent(deliveryId));

        Delivery requested = eventStore.load(deliveryId)
                .orElseThrow();

        DeliveryCancelled first = cancelEvent(requested);
        DeliveryCancelled second = cancelEvent(requested);

        eventStore.append(first);

        assertThrows(
                DeliveryVersionConflictException.class,
                () -> eventStore.append(second)
        );

        assertEquals(
                2, eventStore.loadEvents(deliveryId).size()
        );
    }

    @Test
    void shouldRejectInvalidBusinessTransition() {

        UUID deliveryId = UUID.randomUUID();

        eventStore.append(createEvent(deliveryId));

        Delivery requested = eventStore.load(deliveryId)
                .orElseThrow();

        eventStore.append(cancelEvent(requested));

        DeliveryCancelled invalid = new DeliveryCancelled(
                new EventMetadata(
                        UUID.randomUUID(),
                        deliveryId,
                        3,
                        1,
                        CANCELLED_AT,
                        CLIENT_ID,
                        UUID.randomUUID()
                )
        );

        assertThrows(
                InvalidDeliveryStateException.class,
                () -> eventStore.append(invalid)
        );

        assertEquals(
                2, eventStore.loadEvents(deliveryId).size()
        );
    }
}
package com.logiflow.delivery.integration.command;

import com.logiflow.delivery.application.command.CommandResult;
import com.logiflow.delivery.application.command.CreateDeliveryHandler;
import com.logiflow.delivery.application.idempotency.IdempotencyConflictException;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class CreateDeliveryHandlerIT {

    // These tests commit: a real message would outlive its deleted delivery.
    @MockitoBean
    private DeliveryEventPublisher publisher;

    @Autowired
    private CreateDeliveryHandler handler;

    @Autowired
    private DeliveryEventStore eventStore;

    @Autowired
    private DeliveryQuoteStore quoteStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private CreateDelivery command(
            UUID commandId,
            String actorId,
            String weight
    ) {

        return createCommand(
                commandId,
                actorId,
                PICKUP,
                DESTINATION,
                parcel(weight)
        );
    }

    private CreateDelivery newCommand() {

        return withQuote(quoteStore, command(
                UUID.randomUUID(),
                UUID.randomUUID().toString(),
                "0.500"
        ));
    }

    // The same confirmation, sent again with another weight.
    private CreateDelivery withWeight(CreateDelivery original, String weight) {

        return new CreateDelivery(
                original.commandId(), original.actorId(), original.quoteId(),
                original.pickup(), original.destination(), parcel(weight));
    }

    private int countReceipts(CreateDelivery command) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM DELIVERY_COMMAND_RECEIPTS
                WHERE ACTOR_ID = ?
                  AND COMMAND_ID = ?
                """,
                Integer.class,
                command.actorId(),
                command.commandId().toString()
        );
    }

    @Test
    void shouldCreateDeliveryAndPersistEvent() {

        CreateDelivery command = newCommand();

        CommandResult result = handler.handle(command);

        Delivery delivery = result.delivery();

        assertFalse(result.replayed());

        DeliveryCreated event = assertInstanceOf(
                DeliveryCreated.class,
                result.newEvent().orElseThrow()
        );

        assertEquals(command.actorId(), delivery.clientId());
        assertEquals(DeliveryStatus.REQUESTED, delivery.status());
        assertEquals(1, delivery.version());

        assertEquals(
                command.commandId(),
                event.metadata().commandId()
        );

        assertEquals(
                delivery.id(),
                event.metadata().deliveryId()
        );

        assertEquals(
                1,
                eventStore.loadEvents(delivery.id()).size()
        );

        assertEquals(1, countReceipts(command));

        Delivery persisted = eventStore.load(
                delivery.id()
        ).orElseThrow();

        assertEquals(delivery.id(), persisted.id());
        assertEquals(delivery.status(), persisted.status());
        assertEquals(delivery.createdAt(), persisted.createdAt());
    }

    @Test
    void shouldPersistConfirmedDataAndRestoreItOnReplay() {

        CreateDelivery command = newCommand();

        Delivery created = handler.handle(command).delivery();

        assertTrue(created.reference().matches("LF-\\d{8}-\\d{4,}"));
        assertEquals(command.quoteId(), created.quoteId());
        assertEquals(Money.mad(new BigDecimal("35.00")), created.price());

        String storedPrice = jdbcTemplate.queryForObject(
                """
                SELECT JSON_VALUE(PAYLOAD, '$.price.amount')
                       || ' ' || JSON_VALUE(PAYLOAD, '$.price.currency')
                FROM DELIVERY_EVENTS
                WHERE DELIVERY_ID = ?
                  AND EVENT_TYPE = 'DeliveryCreated'
                """,
                String.class,
                created.id().toString()
        );

        assertEquals("35 MAD", storedPrice);

        // Rebuilt from Oracle only: no quote or price lookup is involved.
        Delivery replayed = eventStore.load(created.id()).orElseThrow();

        assertEquals(created.reference(), replayed.reference());
        assertEquals(created.quoteId(), replayed.quoteId());
        assertEquals(created.price(), replayed.price());
        assertEquals(created.pickup(), replayed.pickup());
        assertEquals(created.destination(), replayed.destination());
        assertEquals(created.parcel(), replayed.parcel());
    }

    @Test
    void shouldProduceSingleEventAndKeepReferenceAndPriceOnRetry() {

        CreateDelivery command = newCommand();

        CommandResult first = handler.handle(command);
        CommandResult second = handler.handle(command);

        assertTrue(second.replayed());
        assertTrue(second.newEvent().isEmpty());

        assertEquals(first.delivery().reference(), second.delivery().reference());
        assertEquals(first.delivery().price(), second.delivery().price());
        assertEquals(first.delivery().quoteId(), second.delivery().quoteId());

        assertEquals(1, eventStore.loadEvents(first.delivery().id()).size());
        assertEquals(1, countReceipts(command));
    }

    @Test
    void shouldRejectSameKeyWithAnotherQuote() {

        CreateDelivery original = newCommand();

        CommandResult first = handler.handle(original);

        CreateDelivery requoted = new CreateDelivery(
                original.commandId(),
                original.actorId(),
                UUID.randomUUID(),
                original.pickup(),
                original.destination(),
                original.parcel()
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> handler.handle(requoted)
        );

        assertEquals(1, eventStore.loadEvents(first.delivery().id()).size());
    }

    @Test
    void shouldGenerateDistinctReferencesForDistinctCommands() {

        Delivery first = handler.handle(newCommand()).delivery();
        Delivery second = handler.handle(newCommand()).delivery();

        assertNotEquals(first.reference(), second.reference());
    }

    @Test
    void shouldReplayIdenticalCommand() {

        CreateDelivery command = newCommand();

        CommandResult first = handler.handle(command);
        CommandResult second = handler.handle(command);

        assertFalse(first.replayed());
        assertTrue(second.replayed());
        assertTrue(second.newEvent().isEmpty());

        assertEquals(
                first.delivery().id(),
                second.delivery().id()
        );

        assertEquals(
                first.delivery().createdAt(),
                second.delivery().createdAt()
        );

        assertEquals(
                1,
                eventStore.loadEvents(
                        first.delivery().id()
                ).size()
        );

        assertEquals(1, countReceipts(command));
    }

    @Test
    void shouldRejectSameKeyWithDifferentRequest() {

        CreateDelivery original = newCommand();

        CommandResult first = handler.handle(original);

        CreateDelivery modified = withWeight(original, "2.000");

        assertThrows(
                IdempotencyConflictException.class,
                () -> handler.handle(modified)
        );

        assertEquals(1, countReceipts(original));

        assertEquals(
                1,
                eventStore.loadEvents(
                        first.delivery().id()
                ).size()
        );
    }

    @Test
    void shouldAllowSameCommandIdForDifferentActors() {

        UUID commandId = UUID.randomUUID();

        CreateDelivery firstCommand = withQuote(quoteStore, command(
                commandId,
                UUID.randomUUID().toString(),
                "0.500"
        ));

        CreateDelivery secondCommand = withQuote(quoteStore, command(
                commandId,
                UUID.randomUUID().toString(),
                "0.500"
        ));

        CommandResult first = handler.handle(firstCommand);
        CommandResult second = handler.handle(secondCommand);

        assertFalse(first.replayed());
        assertFalse(second.replayed());

        assertNotEquals(
                first.delivery().id(),
                second.delivery().id()
        );

        assertEquals(
                firstCommand.actorId(),
                first.delivery().clientId()
        );

        assertEquals(
                secondCommand.actorId(),
                second.delivery().clientId()
        );

        assertEquals(1, countReceipts(firstCommand));
        assertEquals(1, countReceipts(secondCommand));
    }

    @Test
    void shouldTreatEquivalentDecimalWeightsAsSameRequest() {

        CreateDelivery original = newCommand();

        CommandResult first = handler.handle(original);

        CreateDelivery equivalent = withWeight(original, "0.5");

        CommandResult second = handler.handle(equivalent);

        assertTrue(second.replayed());

        assertEquals(
                first.delivery().id(),
                second.delivery().id()
        );

        assertEquals(
                0,
                first.delivery().parcel().weightKg()
                        .compareTo(
                                second.delivery()
                                        .parcel().weightKg()
                        )
        );

        assertEquals(1, countReceipts(original));
    }

    @Test
    void shouldReplayOriginalResultAfterCancellation() {

        CreateDelivery command = newCommand();

        Delivery created = handler.handle(command)
                .delivery();

        CancelDelivery cancellation = new CancelDelivery(
                UUID.randomUUID(),
                created.id(),
                created.clientId(),
                created.version(),
                CANCELLATION
        );

        DeliveryCancelled cancelled = created.cancel(
                cancellation,
                UUID.randomUUID(),
                created.createdAt().plusSeconds(60)
        );

        eventStore.append(cancelled);

        CommandResult replay = handler.handle(command);

        assertTrue(replay.replayed());

        assertEquals(
                created.id(),
                replay.delivery().id()
        );

        assertEquals(
                DeliveryStatus.REQUESTED,
                replay.delivery().status()
        );

        assertEquals(1, replay.delivery().version());

        assertEquals(
                created.createdAt(),
                replay.delivery().updatedAt()
        );

        Delivery current = eventStore.load(
                created.id()
        ).orElseThrow();

        assertEquals(
                DeliveryStatus.CANCELLED,
                current.status()
        );

        assertEquals(2, current.version());

        assertEquals(
                2,
                eventStore.loadEvents(created.id()).size()
        );
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldReplayCommandAcrossCommittedTransactions() {

        CreateDelivery command = newCommand();

        try {

            CommandResult first = handler.handle(command);

            CommandResult second = handler.handle(command);

            assertFalse(first.replayed());
            assertTrue(second.replayed());

            assertEquals(
                    first.delivery().id(),
                    second.delivery().id()
            );

            assertEquals(1, countReceipts(command));

            assertEquals(
                    1,
                    eventStore.loadEvents(
                            first.delivery().id()
                    ).size()
            );

        } finally {

            cleanupCommittedData(command);
        }
    }

    private void cleanupCommittedData(
            CreateDelivery command
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.executeWithoutResult(status -> {

            var deliveryIds = jdbcTemplate.queryForList(
                    """
                    SELECT DELIVERY_ID
                    FROM DELIVERY_COMMAND_RECEIPTS
                    WHERE ACTOR_ID = ?
                      AND COMMAND_ID = ?
                    """,
                    String.class,
                    command.actorId(),
                    command.commandId().toString()
            );

            jdbcTemplate.update(
                    """
                    DELETE FROM DELIVERY_COMMAND_RECEIPTS
                    WHERE ACTOR_ID = ?
                      AND COMMAND_ID = ?
                    """,
                    command.actorId(),
                    command.commandId().toString()
            );

            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_QUOTES WHERE CLIENT_ID = ?",
                    command.actorId()
            );

            for (String deliveryId : deliveryIds) {

                jdbcTemplate.update("DELETE FROM DELIVERY_READ_MODEL WHERE DELIVERY_ID = ?", deliveryId);
                jdbcTemplate.update(
                        """
                        DELETE FROM DELIVERY_EVENTS
                        WHERE DELIVERY_ID = ?
                        """,
                        deliveryId
                );
            }
        });
    }
}

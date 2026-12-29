package com.logiflow.delivery.integration.command;

import com.logiflow.delivery.application.command.CancelDeliveryHandler;
import com.logiflow.delivery.application.command.CommandResult;
import com.logiflow.delivery.application.command.CreateDeliveryHandler;
import com.logiflow.delivery.application.idempotency.IdempotencyConflictException;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.exception.delivery.DeliveryOwnershipException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class CancelDeliveryHandlerIT {

    // These tests commit: a real message would outlive its deleted delivery.
    @MockitoBean
    private DeliveryEventPublisher publisher;

    @Autowired
    private CreateDeliveryHandler createHandler;

    @Autowired
    private CancelDeliveryHandler cancelHandler;

    @Autowired
    private DeliveryEventStore eventStore;

    @Autowired
    private DeliveryQuoteStore quoteStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Delivery delivery;

    private CreateDelivery createCommand;

    @BeforeEach
    void setup() {

        createCommand = withQuote(quoteStore, createCommand(
                UUID.randomUUID(),
                UUID.randomUUID().toString(),
                PICKUP,
                DESTINATION,
                PARCEL
        ));

        delivery = createHandler.handle(createCommand)
                .delivery();
    }

    private CancelDelivery newCommand() {

        return new CancelDelivery(
                UUID.randomUUID(),
                delivery.id(),
                delivery.clientId(),
                delivery.version(),
                CANCELLATION
        );
    }

    private int countReceipts(CancelDelivery command) {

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

    private void assertRequestedDelivery() {

        Delivery current = eventStore.load(delivery.id())
                .orElseThrow();

        assertEquals(
                DeliveryStatus.REQUESTED,
                current.status()
        );

        assertEquals(1, current.version());

        assertEquals(
                1,
                eventStore.loadEvents(delivery.id()).size()
        );
    }

    // ==================================================
    // SUCCESSFUL CANCELLATION
    // ==================================================

    @Test
    void shouldCancelDeliveryAndPersistEvent() {

        CancelDelivery command = newCommand();

        CommandResult result = cancelHandler.handle(command);

        assertFalse(result.replayed());

        DeliveryCancelled event = assertInstanceOf(
                DeliveryCancelled.class,
                result.newEvent().orElseThrow()
        );

        assertEquals(
                DeliveryStatus.CANCELLED,
                result.delivery().status()
        );

        assertEquals(2, result.delivery().version());

        assertEquals(
                command.commandId(),
                event.metadata().commandId()
        );

        assertEquals(
                delivery.clientId(),
                event.metadata().actorId()
        );

        var events = eventStore.loadEvents(delivery.id());

        assertEquals(2, events.size());

        assertInstanceOf(
                DeliveryCreated.class,
                events.get(0)
        );

        assertEquals(event, events.get(1));

        Delivery persisted = eventStore.load(delivery.id())
                .orElseThrow();

        assertEquals(
                DeliveryStatus.CANCELLED,
                persisted.status()
        );

        assertEquals(2, persisted.version());

        assertEquals(
                delivery.createdAt(),
                persisted.createdAt()
        );

        assertEquals(
                event.metadata().occurredAt(),
                persisted.updatedAt()
        );

        assertEquals(1, countReceipts(command));
    }

    @Test
    void shouldPersistReasonAndCommentAndRestoreThemOnReplay() {

        CancelDelivery command = newCommand();

        Delivery cancelled = cancelHandler.handle(command).delivery();

        assertEquals(CANCELLATION, cancelled.cancellation());

        String storedPayload = jdbcTemplate.queryForObject(
                """
                SELECT JSON_VALUE(PAYLOAD, '$.reason')
                       || '|' || JSON_VALUE(PAYLOAD, '$.comment')
                FROM DELIVERY_EVENTS
                WHERE DELIVERY_ID = ?
                  AND EVENT_TYPE = 'DeliveryCancelled'
                """,
                String.class,
                delivery.id().toString()
        );

        assertEquals("OTHER|The recipient is unavailable.", storedPayload);

        Delivery replayed = eventStore.load(delivery.id()).orElseThrow();

        assertEquals(DeliveryStatus.CANCELLED, replayed.status());
        assertEquals(CANCELLATION, replayed.cancellation());
        assertEquals(delivery.reference(), replayed.reference());
        assertEquals(delivery.price(), replayed.price());
    }

    @Test
    void shouldRecordListedReasonWithoutComment() {

        CancelDelivery command = new CancelDelivery(
                UUID.randomUUID(),
                delivery.id(),
                delivery.clientId(),
                delivery.version(),
                new CancellationDetails(CancellationReason.CHANGE_OF_PLANS, null)
        );

        cancelHandler.handle(command);

        Delivery replayed = eventStore.load(delivery.id()).orElseThrow();

        assertEquals(
                CancellationReason.CHANGE_OF_PLANS,
                replayed.cancellation().reason()
        );
        assertNull(replayed.cancellation().comment());
    }

    // ==================================================
    // BUSINESS RULES
    // ==================================================

    @Test
    void shouldRejectUnknownDelivery() {

        CancelDelivery command = new CancelDelivery(
                UUID.randomUUID(),
                UUID.randomUUID(),
                delivery.clientId(),
                1,
                CANCELLATION
        );

        assertThrows(
                DeliveryNotFoundException.class,
                () -> cancelHandler.handle(command)
        );

        assertTrue(
                eventStore.loadEvents(
                        command.deliveryId()
                ).isEmpty()
        );

        assertEquals(0, countReceipts(command));

        assertRequestedDelivery();
    }

    @Test
    void shouldRejectCancellationByAnotherClient() {

        CancelDelivery command = new CancelDelivery(
                UUID.randomUUID(),
                delivery.id(),
                UUID.randomUUID().toString(),
                1,
                CANCELLATION
        );

        assertThrows(
                DeliveryOwnershipException.class,
                () -> cancelHandler.handle(command)
        );

        assertEquals(0, countReceipts(command));

        assertRequestedDelivery();
    }

    @Test
    void shouldRejectIncorrectVersion() {

        CancelDelivery command = new CancelDelivery(
                UUID.randomUUID(),
                delivery.id(),
                delivery.clientId(),
                2,
                CANCELLATION
        );

        assertThrows(
                DeliveryVersionConflictException.class,
                () -> cancelHandler.handle(command)
        );

        assertEquals(0, countReceipts(command));

        assertRequestedDelivery();
    }

    @Test
    void shouldRejectAlreadyCancelledDelivery() {

        cancelHandler.handle(newCommand());

        CancelDelivery command = new CancelDelivery(
                UUID.randomUUID(),
                delivery.id(),
                delivery.clientId(),
                2,
                CANCELLATION
        );

        assertThrows(
                InvalidDeliveryStateException.class,
                () -> cancelHandler.handle(command)
        );

        assertEquals(0, countReceipts(command));

        assertEquals(
                2,
                eventStore.loadEvents(delivery.id()).size()
        );
    }

    // ==================================================
    // IDEMPOTENCY
    // ==================================================

    @Test
    void shouldReplayIdenticalCancellation() {

        CancelDelivery command = newCommand();

        CommandResult first = cancelHandler.handle(command);
        CommandResult second = cancelHandler.handle(command);

        assertFalse(first.replayed());

        assertTrue(second.replayed());

        assertTrue(second.newEvent().isEmpty());

        assertEquals(
                first.delivery().id(),
                second.delivery().id()
        );

        assertEquals(
                first.delivery().updatedAt(),
                second.delivery().updatedAt()
        );

        assertEquals(
                DeliveryStatus.CANCELLED,
                second.delivery().status()
        );

        assertEquals(2, second.delivery().version());

        assertEquals(
                first.delivery().cancellation(),
                second.delivery().cancellation()
        );

        assertEquals(1, countReceipts(command));

        assertEquals(
                2,
                eventStore.loadEvents(delivery.id()).size()
        );
    }

    @Test
    void shouldRejectSameKeyWithDifferentVersion() {

        CancelDelivery original = newCommand();

        cancelHandler.handle(original);

        CancelDelivery modified = new CancelDelivery(
                original.commandId(),
                original.deliveryId(),
                original.actorId(),
                2,
                CANCELLATION
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> cancelHandler.handle(modified)
        );

        assertEquals(1, countReceipts(original));

        assertEquals(
                2,
                eventStore.loadEvents(delivery.id()).size()
        );
    }

    @Test
    void shouldRejectSameKeyWithDifferentDelivery() {

        CancelDelivery original = newCommand();

        cancelHandler.handle(original);

        CancelDelivery modified = new CancelDelivery(
                original.commandId(),
                UUID.randomUUID(),
                original.actorId(),
                original.expectedVersion(),
                CANCELLATION
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> cancelHandler.handle(modified)
        );

        assertEquals(1, countReceipts(original));

        assertEquals(
                2,
                eventStore.loadEvents(delivery.id()).size()
        );
    }

    @Test
    void shouldRejectReuseOfCreationCommandId() {

        CancelDelivery command = new CancelDelivery(
                createCommand.commandId(),
                delivery.id(),
                delivery.clientId(),
                1,
                CANCELLATION
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> cancelHandler.handle(command)
        );

        assertEquals(1, countReceipts(command));

        assertRequestedDelivery();
    }

    @Test
    void shouldRejectSameKeyWithDifferentReasonOrComment() {

        CancelDelivery original = newCommand();

        cancelHandler.handle(original);

        CancelDelivery otherReason = new CancelDelivery(
                original.commandId(),
                original.deliveryId(),
                original.actorId(),
                original.expectedVersion(),
                new CancellationDetails(
                        CancellationReason.CHANGE_OF_PLANS,
                        original.cancellation().comment()
                )
        );

        CancelDelivery otherComment = new CancelDelivery(
                original.commandId(),
                original.deliveryId(),
                original.actorId(),
                original.expectedVersion(),
                new CancellationDetails(
                        CancellationReason.OTHER,
                        "Another comment"
                )
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> cancelHandler.handle(otherReason)
        );

        assertThrows(
                IdempotencyConflictException.class,
                () -> cancelHandler.handle(otherComment)
        );

        assertEquals(1, countReceipts(original));

        assertEquals(
                2,
                eventStore.loadEvents(delivery.id()).size()
        );
    }

    // ==================================================
    // CLEANUP
    // ==================================================

    @AfterEach
    void cleanup() {

        if (delivery == null) {

            return;
        }

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {

            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_QUOTES WHERE CLIENT_ID = ?",
                    delivery.clientId()
            );

            jdbcTemplate.update(
                    """
                    DELETE FROM DELIVERY_COMMAND_RECEIPTS
                    WHERE DELIVERY_ID = ?
                    """,
                    delivery.id().toString()
            );

            jdbcTemplate.update("DELETE FROM DELIVERY_READ_MODEL WHERE DELIVERY_ID = ?", delivery.id().toString());
            jdbcTemplate.update(
                    """
                    DELETE FROM DELIVERY_EVENTS
                    WHERE DELIVERY_ID = ?
                    """,
                    delivery.id().toString()
            );
        });
    }
}

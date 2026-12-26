package com.logiflow.delivery.integration.command;

import com.logiflow.delivery.DeliveryFixtures;
import com.logiflow.delivery.application.command.CancelDeliveryHandler;
import com.logiflow.delivery.application.command.CommandResult;
import com.logiflow.delivery.application.command.CreateDeliveryHandler;
import com.logiflow.delivery.application.idempotency.CommandIdempotency;
import com.logiflow.delivery.application.idempotency.IdempotencyConflictException;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;
import com.logiflow.delivery.infrastructure.persistence.JdbcCommandReceiptStore;
import com.logiflow.delivery.infrastructure.persistence.JdbcDeliveryQuoteStore;
import com.logiflow.delivery.infrastructure.persistence.JdbcDeliveryReferenceGenerator;
import com.logiflow.delivery.infrastructure.persistence.event.DeliveryEventSerializer;
import com.logiflow.delivery.infrastructure.persistence.event.JdbcDeliveryEventStore;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Duplicates, divergent key reuse, retries after failure and restarts,
 * with every transaction really committed in Oracle.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class DeliveryIdempotencyRecoveryIT {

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

    private String actorId;

    @BeforeEach
    void setup() {
        actorId = UUID.randomUUID().toString();
    }

    // ==================================================
    // HELPERS
    // ==================================================

    private CreateDelivery createCommand(UUID commandId, String weight) {
        return withQuote(quoteStore, DeliveryFixtures.createCommand(
                commandId, actorId, PICKUP, DESTINATION, parcel(weight)));
    }

    private CancelDelivery cancelCommand(
            UUID commandId, Delivery delivery, CancellationDetails details
    ) {
        return new CancelDelivery(
                commandId, delivery.id(), actorId, delivery.version(), details);
    }

    private TransactionTemplate transaction() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return transaction;
    }

    private int countEvents() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM DELIVERY_EVENTS WHERE ACTOR_ID = ?",
                Integer.class, actorId);
    }

    private int countReceipts() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM DELIVERY_COMMAND_RECEIPTS WHERE ACTOR_ID = ?",
                Integer.class, actorId);
    }

    // The outcome of one concurrent attempt: a result or an idempotency conflict.
    private record Attempt(CommandResult result, IdempotencyConflictException conflict) {

        static Attempt of(Callable<CommandResult> call) throws Exception {
            try {
                return new Attempt(call.call(), null);
            } catch (IdempotencyConflictException exception) {
                return new Attempt(null, exception);
            }
        }

        boolean succeeded() {
            return result != null;
        }
    }

    private List<Attempt> race(
            Callable<CommandResult> first,
            Callable<CommandResult> second
    ) throws Exception {

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);

        try {
            Future<Attempt> firstFuture = executor.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                return Attempt.of(first);
            });
            Future<Attempt> secondFuture = executor.submit(() -> {
                start.await(30, TimeUnit.SECONDS);
                return Attempt.of(second);
            });

            return List.of(
                    firstFuture.get(60, TimeUnit.SECONDS),
                    secondFuture.get(60, TimeUnit.SECONDS)
            );
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS),
                    "Concurrent workers did not terminate");
        }
    }

    private static class ForcedRollbackException extends RuntimeException {
    }

    // ==================================================
    // DIVERGENT KEY REUSE UNDER CONCURRENCY
    // ==================================================

    @Test
    void shouldAcceptOnlyOneOfTwoConcurrentDivergentCreations() throws Exception {

        UUID sharedKey = UUID.randomUUID();
        CreateDelivery original = createCommand(sharedKey, "0.500");
        CreateDelivery divergent = createCommand(sharedKey, "2.000");

        List<Attempt> attempts = race(
                () -> createHandler.handle(original),
                () -> createHandler.handle(divergent)
        );

        assertEquals(1L, attempts.stream().filter(Attempt::succeeded).count());
        assertEquals(1L, attempts.stream().filter(attempt -> !attempt.succeeded()).count());

        CommandResult winner = attempts.stream()
                .filter(Attempt::succeeded).findFirst().orElseThrow().result();

        assertFalse(winner.replayed());
        assertEquals(1, countEvents());
        assertEquals(1, countReceipts());
        assertEquals(1, eventStore.loadEvents(winner.delivery().id()).size());
    }

    @Test
    void shouldAcceptOnlyOneOfTwoConcurrentDivergentCancellations() throws Exception {

        Delivery created = createHandler.handle(createCommand(UUID.randomUUID(), "0.500"))
                .delivery();

        UUID sharedKey = UUID.randomUUID();
        CancelDelivery original = cancelCommand(sharedKey, created, CANCELLATION);
        CancelDelivery divergent = cancelCommand(sharedKey, created,
                new CancellationDetails(CancellationReason.CHANGE_OF_PLANS, null));

        List<Attempt> attempts = race(
                () -> cancelHandler.handle(original),
                () -> cancelHandler.handle(divergent)
        );

        assertEquals(1L, attempts.stream().filter(Attempt::succeeded).count());

        Delivery winner = attempts.stream()
                .filter(Attempt::succeeded).findFirst().orElseThrow().result().delivery();

        List<DeliveryEvent> history = eventStore.loadEvents(created.id());

        assertEquals(2, history.size());
        assertEquals(2, countReceipts());

        DeliveryCancelled stored = assertInstanceOf(DeliveryCancelled.class, history.get(1));
        assertEquals(winner.cancellation(), stored.cancellation());
    }

    // ==================================================
    // RECOVERY
    // ==================================================

    @Test
    void shouldRetrySameKeyAfterRolledBackAttempt() {

        CreateDelivery command = createCommand(UUID.randomUUID(), "0.500");

        // First attempt: the handler succeeds, then the surrounding transaction fails,
        // as after a timeout. Nothing is committed.
        assertThrows(ForcedRollbackException.class, () ->
                transaction().executeWithoutResult(status -> {
                    createHandler.handle(command);
                    throw new ForcedRollbackException();
                }));

        assertEquals(0, countEvents());
        assertEquals(0, countReceipts());

        CommandResult retry = createHandler.handle(command);
        CommandResult replay = createHandler.handle(command);

        assertFalse(retry.replayed());
        assertTrue(replay.replayed());
        assertEquals(retry.delivery().id(), replay.delivery().id());
        assertEquals(1, countEvents());
        assertEquals(1, countReceipts());
    }

    @Test
    void shouldReplayOriginalResultsAfterRestart() {

        CreateDelivery create = createCommand(UUID.randomUUID(), "0.500");
        Delivery created = createHandler.handle(create).delivery();

        CancelDelivery cancel = cancelCommand(UUID.randomUUID(), created, CANCELLATION);
        Delivery cancelled = cancelHandler.handle(cancel).delivery();

        // New instances share no state with the running application, as after a restart.
        DeliveryEventStore restartedStore =
                new JdbcDeliveryEventStore(
                        jdbcTemplate, new DeliveryEventSerializer(), publisher);
        CommandIdempotency restartedIdempotency = new CommandIdempotency(
                new JdbcCommandReceiptStore(jdbcTemplate), restartedStore);
        CreateDeliveryHandler restartedCreate = new CreateDeliveryHandler(
                restartedStore, restartedIdempotency,
                new JdbcDeliveryReferenceGenerator(jdbcTemplate),
                new JdbcDeliveryQuoteStore(jdbcTemplate), Clock.systemUTC());
        CancelDeliveryHandler restartedCancel =
                new CancelDeliveryHandler(restartedStore, restartedIdempotency);

        CommandResult createReplay = transaction().execute(status -> restartedCreate.handle(create));
        CommandResult cancelReplay = transaction().execute(status -> restartedCancel.handle(cancel));

        assertTrue(createReplay.replayed());
        assertEquals(created.id(), createReplay.delivery().id());
        assertEquals(created.reference(), createReplay.delivery().reference());
        assertEquals(created.price(), createReplay.delivery().price());
        assertEquals(DeliveryStatus.REQUESTED, createReplay.delivery().status());

        assertTrue(cancelReplay.replayed());
        assertEquals(cancelled.cancellation(), cancelReplay.delivery().cancellation());
        assertEquals(cancelled.updatedAt(), cancelReplay.delivery().updatedAt());

        assertEquals(2, countEvents());
        assertEquals(2, countReceipts());
    }

    // ==================================================
    // DUPLICATE EVENTS
    // ==================================================

    @Test
    void shouldRejectDuplicateEventsWithoutChangingHistory() {

        CommandResult result = createHandler.handle(createCommand(UUID.randomUUID(), "0.500"));
        DeliveryCreated created = assertInstanceOf(
                DeliveryCreated.class, result.newEvent().orElseThrow());

        // The same event appended twice.
        assertThrows(DeliveryVersionConflictException.class, () -> eventStore.append(created));

        // A new version that reuses an existing event ID.
        DeliveryCancelled reusedId = new DeliveryCancelled(
                new EventMetadata(
                        created.metadata().eventId(),
                        created.metadata().deliveryId(),
                        2,
                        2,
                        created.metadata().occurredAt().plusSeconds(60),
                        actorId,
                        UUID.randomUUID()
                ),
                CANCELLATION
        );

        assertThrows(IllegalArgumentException.class, () -> eventStore.append(reusedId));

        List<DeliveryEvent> history = eventStore.loadEvents(created.metadata().deliveryId());

        assertEquals(List.of(created), history);
        assertEquals(1, countEvents());
    }

    // ==================================================
    // CLEANUP
    // ==================================================

    @AfterEach
    void cleanup() {

        transaction().executeWithoutResult(status -> {
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_COMMAND_RECEIPTS WHERE ACTOR_ID = ?", actorId);
            jdbcTemplate.update("DELETE FROM DELIVERY_READ_MODEL WHERE CLIENT_ID = ?", actorId);
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_EVENTS WHERE ACTOR_ID = ?", actorId);
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_QUOTES WHERE CLIENT_ID = ?", actorId);
        });
    }
}

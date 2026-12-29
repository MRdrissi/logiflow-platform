package com.logiflow.delivery.integration.persistence;

import com.logiflow.delivery.application.command.CancelDeliveryHandler;
import com.logiflow.delivery.application.command.CommandResult;
import com.logiflow.delivery.application.command.CreateDeliveryHandler;
import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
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
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class DeliveryWriteConsistencyIT {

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

    // ==================================================
    // TEST FIXTURES
    // ==================================================

    @BeforeEach
    void setup() {

        actorId = UUID.randomUUID().toString();
    }

    private CreateDelivery newCreateCommand() {

        return withQuote(quoteStore, createCommand(
                UUID.randomUUID(),
                actorId,
                PICKUP,
                DESTINATION,
                PARCEL
        ));
    }

    private CancelDelivery newCancelCommand(
            Delivery delivery
    ) {

        return new CancelDelivery(
                UUID.randomUUID(),
                delivery.id(),
                actorId,
                delivery.version(),
                CANCELLATION
        );
    }

    private TransactionTemplate transaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        return transaction;
    }

    // ==================================================
    // DATABASE ASSERTION HELPERS
    // ==================================================

    private int countEvents() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM DELIVERY_EVENTS
                WHERE ACTOR_ID = ?
                """,
                Integer.class,
                actorId
        );
    }

    private int countReceipts() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM DELIVERY_COMMAND_RECEIPTS
                WHERE ACTOR_ID = ?
                """,
                Integer.class,
                actorId
        );
    }

    private int countReceipts(UUID commandId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM DELIVERY_COMMAND_RECEIPTS
                WHERE ACTOR_ID = ?
                  AND COMMAND_ID = ?
                """,
                Integer.class,
                actorId,
                commandId.toString()
        );
    }

    private void assertCancelledHistory(UUID deliveryId) {

        var events = eventStore.loadEvents(deliveryId);

        assertEquals(2, events.size());

        assertInstanceOf(
                DeliveryCreated.class,
                events.get(0)
        );

        assertInstanceOf(
                DeliveryCancelled.class,
                events.get(1)
        );

        assertEquals(
                List.of(1, 2),
                events.stream()
                        .map(event ->
                                event.metadata().aggregateVersion()
                        )
                        .toList()
        );

        Delivery current = eventStore.load(deliveryId)
                .orElseThrow();

        assertEquals(
                DeliveryStatus.CANCELLED,
                current.status()
        );

        assertEquals(2, current.version());
    }

    // ==================================================
    // CONCURRENCY HELPERS
    // ==================================================

    private void await(CyclicBarrier barrier) {

        try {

            barrier.await(30, TimeUnit.SECONDS);

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Worker interrupted",
                    exception
            );

        } catch (
                BrokenBarrierException |
                TimeoutException exception
        ) {

            throw new IllegalStateException(
                    "Concurrent workers could not synchronize",
                    exception
            );
        }
    }

    private <T> List<T> race(
            Callable<T> first,
            Callable<T> second
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CyclicBarrier start = new CyclicBarrier(2);

        try {

            Future<T> firstFuture = executor.submit(() -> {

                await(start);

                return first.call();
            });

            Future<T> secondFuture = executor.submit(() -> {

                await(start);

                return second.call();
            });

            return List.of(
                    firstFuture.get(60, TimeUnit.SECONDS),
                    secondFuture.get(60, TimeUnit.SECONDS)
            );

        } finally {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Concurrent workers did not terminate"
            );
        }
    }

    private record CancellationAttempt(
            CancelDelivery command,
            CommandResult result,
            DeliveryVersionConflictException conflict
    ) {

        boolean succeeded() {

            return result != null;
        }
    }

    private CancellationAttempt attemptCancellation(
            CancelDelivery command,
            CyclicBarrier afterRead
    ) {

        try {

            CommandResult result =
                    transaction().execute(status -> {

                        Delivery snapshot = eventStore.load(
                                command.deliveryId()
                        ).orElseThrow();

                        assertEquals(
                                command.expectedVersion(),
                                snapshot.version()
                        );

                        // Both transactions must observe version 1
                        // before attempting the cancellation.
                        await(afterRead);

                        return cancelHandler.handle(command);
                    });

            return new CancellationAttempt(
                    command,
                    result,
                    null
            );

        } catch (DeliveryVersionConflictException exception) {

            return new CancellationAttempt(
                    command,
                    null,
                    exception
            );
        }
    }

    private static class ForcedRollbackException
            extends RuntimeException {
    }

    // ==================================================
    // TRANSACTION ROLLBACK
    // ==================================================

    @Test
    void shouldRollbackCreationEventAndReceipt() {

        CreateDelivery command = newCreateCommand();

        assertThrows(
                ForcedRollbackException.class,
                () -> transaction().executeWithoutResult(status -> {

                    CommandResult result =
                            createHandler.handle(command);

                    assertFalse(result.replayed());

                    assertEquals(1, countEvents());
                    assertEquals(1, countReceipts());

                    throw new ForcedRollbackException();
                })
        );

        // Neither write must survive the rollback.
        assertEquals(0, countEvents());
        assertEquals(0, countReceipts());

        // The same command must remain retryable.
        CommandResult retry = createHandler.handle(command);

        assertFalse(retry.replayed());

        assertEquals(
                DeliveryStatus.REQUESTED,
                retry.delivery().status()
        );

        assertEquals(1, retry.delivery().version());

        assertEquals(1, countEvents());
        assertEquals(1, countReceipts());
    }

    @Test
    void shouldRollbackCancellationEventAndReceipt() {

        Delivery created = createHandler.handle(
                newCreateCommand()
        ).delivery();

        CancelDelivery command =
                newCancelCommand(created);

        assertThrows(
                ForcedRollbackException.class,
                () -> transaction().executeWithoutResult(status -> {

                    CommandResult result =
                            cancelHandler.handle(command);

                    assertEquals(
                            DeliveryStatus.CANCELLED,
                            result.delivery().status()
                    );

                    assertEquals(2, countEvents());
                    assertEquals(2, countReceipts());

                    throw new ForcedRollbackException();
                })
        );

        Delivery current = eventStore.load(created.id())
                .orElseThrow();

        assertEquals(
                DeliveryStatus.REQUESTED,
                current.status()
        );

        assertEquals(1, current.version());

        assertEquals(1, countEvents());
        assertEquals(1, countReceipts());

        assertEquals(
                0,
                countReceipts(command.commandId())
        );

        // Retrying the rolled-back command must succeed.
        CommandResult retry = cancelHandler.handle(command);

        assertFalse(retry.replayed());

        assertCancelledHistory(created.id());

        assertEquals(2, countEvents());
        assertEquals(2, countReceipts());
    }

    // ==================================================
    // CONCURRENT IDEMPOTENCY
    // ==================================================

    @Test
    void shouldCreateOnlyOneDeliveryForConcurrentIdenticalCommands()
            throws Exception {

        CreateDelivery command = newCreateCommand();

        List<CommandResult> results = race(
                () -> createHandler.handle(command),
                () -> createHandler.handle(command)
        );

        CommandResult first = results.get(0);
        CommandResult second = results.get(1);

        assertEquals(
                1L,
                results.stream()
                        .filter(CommandResult::replayed)
                        .count()
        );

        assertEquals(
                first.delivery().id(),
                second.delivery().id()
        );

        assertEquals(
                first.delivery().createdAt(),
                second.delivery().createdAt()
        );

        assertEquals(
                DeliveryStatus.REQUESTED,
                first.delivery().status()
        );

        assertEquals(
                DeliveryStatus.REQUESTED,
                second.delivery().status()
        );

        assertEquals(1, first.delivery().version());
        assertEquals(1, second.delivery().version());

        assertEquals(
                1,
                eventStore.loadEvents(
                        first.delivery().id()
                ).size()
        );

        assertEquals(1, countEvents());
        assertEquals(1, countReceipts());
    }

    @Test
    void shouldCancelOnlyOnceForConcurrentIdenticalCommands()
            throws Exception {

        Delivery created = createHandler.handle(
                newCreateCommand()
        ).delivery();

        CancelDelivery command =
                newCancelCommand(created);

        List<CommandResult> results = race(
                () -> cancelHandler.handle(command),
                () -> cancelHandler.handle(command)
        );

        assertEquals(
                1L,
                results.stream()
                        .filter(CommandResult::replayed)
                        .count()
        );

        for (CommandResult result : results) {

            assertEquals(
                    created.id(),
                    result.delivery().id()
            );

            assertEquals(
                    DeliveryStatus.CANCELLED,
                    result.delivery().status()
            );

            assertEquals(2, result.delivery().version());
        }

        assertEquals(
                results.get(0).delivery().updatedAt(),
                results.get(1).delivery().updatedAt()
        );

        assertCancelledHistory(created.id());

        assertEquals(2, countEvents());
        assertEquals(2, countReceipts());

        assertEquals(
                1,
                countReceipts(command.commandId())
        );
    }

    // ==================================================
    // OPTIMISTIC CONCURRENCY CONTROL
    // ==================================================

    @Test
    void shouldRejectOneOfTwoConcurrentDistinctCancellations()
            throws Exception {

        Delivery created = createHandler.handle(
                newCreateCommand()
        ).delivery();

        CancelDelivery first =
                newCancelCommand(created);

        CancelDelivery second =
                newCancelCommand(created);

        assertNotEquals(
                first.commandId(),
                second.commandId()
        );

        CyclicBarrier afterRead = new CyclicBarrier(2);

        List<CancellationAttempt> attempts = race(
                () -> attemptCancellation(first, afterRead),
                () -> attemptCancellation(second, afterRead)
        );

        assertEquals(
                1L,
                attempts.stream()
                        .filter(CancellationAttempt::succeeded)
                        .count()
        );

        CancellationAttempt winner = attempts.stream()
                .filter(CancellationAttempt::succeeded)
                .findFirst()
                .orElseThrow();

        CancellationAttempt loser = attempts.stream()
                .filter(attempt -> !attempt.succeeded())
                .findFirst()
                .orElseThrow();

        assertFalse(winner.result().replayed());

        assertNotNull(loser.conflict());

        assertEquals(
                1,
                countReceipts(winner.command().commandId())
        );

        assertEquals(
                0,
                countReceipts(loser.command().commandId())
        );

        assertCancelledHistory(created.id());

        var events = eventStore.loadEvents(created.id());

        assertEquals(
                winner.command().commandId(),
                events.get(1).metadata().commandId()
        );

        assertEquals(2, countEvents());
        assertEquals(2, countReceipts());
    }

    @Test
    void shouldKeepOnlyTheFirstOfACancellationAndADeparture() throws Exception {

        // Neither side is favoured, so the race runs several times.
        for (int attempt = 0; attempt < 5; attempt++) {

            Delivery created = createHandler.handle(newCreateCommand()).delivery();
            var assignment = new DeliveryAssignment(UUID.randomUUID(), UUID.randomUUID());
            transaction().executeWithoutResult(status -> eventStore.append(created.assign(
                    new AssignDelivery(UUID.randomUUID(), created.id(), 1, assignment),
                    UUID.randomUUID(), Instant.now())));

            Delivery scheduled = eventStore.load(created.id()).orElseThrow();
            CancelDelivery cancel = newCancelCommand(scheduled);
            CyclicBarrier afterRead = new CyclicBarrier(2);

            List<Boolean> saved = race(
                    () -> attemptCancellation(cancel, afterRead).succeeded(),
                    () -> attemptDeparture(created.id(), assignment, afterRead)
            );

            assertEquals(1, saved.stream().filter(won -> won).count());

            Delivery current = eventStore.load(created.id()).orElseThrow();
            assertEquals(3, current.version());
            assertEquals(saved.get(0) ? DeliveryStatus.CANCELLED : DeliveryStatus.PICKING_UP, current.status());

            // The loser reloads the delivery and is still refused.
            if (saved.get(0)) {
                assertThrows(InvalidDeliveryStateException.class, () -> current.startPickup(
                        new StartPickup(UUID.randomUUID(), created.id(), 3, assignment),
                        UUID.randomUUID(), Instant.now()));
            } else {
                assertThrows(InvalidDeliveryStateException.class,
                        () -> cancelHandler.handle(newCancelCommand(current)));
            }
        }
    }

    private boolean attemptDeparture(UUID deliveryId, DeliveryAssignment assignment, CyclicBarrier afterRead) {

        try {

            transaction().executeWithoutResult(status -> {

                Delivery snapshot = eventStore.load(deliveryId).orElseThrow();
                await(afterRead);
                eventStore.append(snapshot.startPickup(
                        new StartPickup(UUID.randomUUID(), deliveryId, snapshot.version(), assignment),
                        UUID.randomUUID(), Instant.now()));
            });

            return true;

        } catch (DeliveryVersionConflictException exception) {

            return false;
        }
    }

    // ==================================================
    // EVENT REPLAY AND HISTORICAL VERSIONS
    // ==================================================

    @Test
    void shouldReconstructHistoricalVersionsAndReplayCommands() {

        CreateDelivery creation = newCreateCommand();

        Delivery created = createHandler.handle(creation)
                .delivery();

        var originalHistory =
                eventStore.loadEvents(created.id());

        assertEquals(1, originalHistory.size());

        CancelDelivery cancellation =
                newCancelCommand(created);

        cancelHandler.handle(cancellation);

        Delivery versionOne = eventStore.loadAtVersion(
                created.id(),
                1
        ).orElseThrow();

        Delivery versionTwo = eventStore.loadAtVersion(
                created.id(),
                2
        ).orElseThrow();

        assertEquals(
                DeliveryStatus.REQUESTED,
                versionOne.status()
        );

        assertEquals(
                DeliveryStatus.CANCELLED,
                versionTwo.status()
        );

        assertEquals(1, versionOne.version());
        assertEquals(2, versionTwo.version());

        assertEquals(
                versionOne.createdAt(),
                versionTwo.createdAt()
        );

        assertTrue(
                eventStore.loadAtVersion(
                        created.id(),
                        3
                ).isEmpty()
        );

        // Replaying creation must return version 1,
        // not the current cancelled version.
        CommandResult createReplay =
                createHandler.handle(creation);

        CommandResult cancelReplay =
                cancelHandler.handle(cancellation);

        assertTrue(createReplay.replayed());
        assertTrue(cancelReplay.replayed());

        assertEquals(
                DeliveryStatus.REQUESTED,
                createReplay.delivery().status()
        );

        assertEquals(
                DeliveryStatus.CANCELLED,
                cancelReplay.delivery().status()
        );

        assertEquals(1, createReplay.delivery().version());
        assertEquals(2, cancelReplay.delivery().version());

        var finalHistory =
                eventStore.loadEvents(created.id());

        // The original creation event must remain unchanged.
        assertEquals(
                originalHistory.get(0),
                finalHistory.get(0)
        );

        assertCancelledHistory(created.id());

        assertEquals(2, countEvents());
        assertEquals(2, countReceipts());
    }

    // ==================================================
    // CLEANUP
    // ==================================================

    @AfterEach
    void cleanup() {

        if (actorId == null) {

            return;
        }

        transaction().executeWithoutResult(status -> {

            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_QUOTES WHERE CLIENT_ID = ?",
                    actorId
            );

            jdbcTemplate.update(
                    """
                    DELETE FROM DELIVERY_COMMAND_RECEIPTS
                    WHERE ACTOR_ID = ?
                    """,
                    actorId
            );

            // The assignments and departures have another actor.
            jdbcTemplate.update("""
                    DELETE FROM DELIVERY_EVENTS WHERE DELIVERY_ID IN (
                        SELECT DELIVERY_ID FROM DELIVERY_READ_MODEL WHERE CLIENT_ID = ?)
                    """, actorId);
            jdbcTemplate.update("DELETE FROM DELIVERY_READ_MODEL WHERE CLIENT_ID = ?", actorId);
            jdbcTemplate.update(
                    """
                    DELETE FROM DELIVERY_EVENTS
                    WHERE ACTOR_ID = ?
                    """,
                    actorId
            );
        });
    }
}

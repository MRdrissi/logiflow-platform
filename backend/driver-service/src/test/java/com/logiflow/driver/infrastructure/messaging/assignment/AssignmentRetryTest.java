package com.logiflow.driver.infrastructure.messaging.assignment;

import com.logiflow.driver.config.AssignmentConfig;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.domain.service.planning.TravelEstimator;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;
import com.logiflow.driver.infrastructure.persistence.BreakdownStore;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AssignmentRetryTest {

    private final AssignmentStore store = mock(AssignmentStore.class);
    private final BreakdownStore breakdowns = mock(BreakdownStore.class);
    private final AssignmentProposer proposer = mock(AssignmentProposer.class);
    private final AssignmentRetry retry = new AssignmentRetry(store, breakdowns, proposer,
            TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));
    private final DeliveryJob job = new DeliveryJob(MISSION.reference(), MISSION.pickup(),
            MISSION.destination(), new DeliveryJob.Load("DOCUMENTS", BigDecimal.ONE, false, BigDecimal.ONE));
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final UUID correlation = UUID.randomUUID();

    private void waiting(UUID... deliveries) {
        when(store.waiting(NOW)).thenReturn(List.of(deliveries));
        for (UUID delivery : deliveries) {
            when(store.pending(delivery))
                    .thenReturn(Optional.of(new AssignmentStore.Pending(correlation, job)));
        }
    }

    @Test
    void aFailureDoesNotStopTheOtherDeliveries() {
        waiting(first, second);
        when(proposer.propose(first, correlation, job)).thenThrow(new IllegalStateException());
        retry.retryAll();
        verify(proposer).propose(second, correlation, job);
    }

    @Test
    void theStateIsReadAgainAfterTheLock() {
        waiting(first);
        when(store.pending(first)).thenReturn(Optional.empty());
        retry.retryAll();
        var order = inOrder(store);
        order.verify(store).lock(first);
        order.verify(store).pending(first);
        verifyNoInteractions(proposer);
    }

    @Test
    void theDeliveriesLeftByABreakdownAreReleasedBeforeTheSearch() {
        when(breakdowns.abandoned()).thenReturn(List.of(first, second));
        doThrow(new IllegalStateException()).when(store).release(first, NOW);
        waiting(second);
        retry.retryAll();
        var order = inOrder(store, proposer);
        order.verify(store).release(second, NOW);
        order.verify(proposer).propose(second, correlation, job);
    }

    @Test
    void aBufferedEventIsAppliedFirst() {
        waiting(first);
        when(store.hasFuture(first)).thenReturn(true);
        retry.retryAll();
        verify(proposer, never()).propose(any(), any(), any());
    }

    @Test
    void runsByItselfOnlyWhenTheAssignmentIsEnabled() {
        var runner = new ApplicationContextRunner()
                .withUserConfiguration(AssignmentConfig.class, AssignmentRetry.class)
                .withBean(AssignmentStore.class, () -> store)
                .withBean(BreakdownStore.class, () -> breakdowns)
                .withBean(AssignmentProposer.class, () -> proposer)
                .withBean(TransactionOperations.class, TransactionOperations::withoutTransaction)
                .withBean(Clock.class, () -> Clock.fixed(NOW, ZoneOffset.UTC))
                .withBean(TravelEstimator.class, () -> mock(TravelEstimator.class))
                .withPropertyValues("logiflow.assignment.retry-interval=50ms");

        runner.run(context -> assertTrue(context.getBeansOfType(AssignmentRetry.class).isEmpty()));
        runner.withPropertyValues("logiflow.assignment.enabled=true").run(context ->
                verify(store, timeout(5000).atLeast(2)).waiting(NOW));
    }
}

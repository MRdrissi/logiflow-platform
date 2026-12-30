package com.logiflow.driver.infrastructure.messaging.assignment;

import com.logiflow.driver.infrastructure.persistence.AssignmentStore;
import com.logiflow.driver.infrastructure.persistence.BreakdownStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

// A driver may have started a shift, a cancellation may have freed a place, or a breakdown
// may have left deliveries without a driver.
@Component
@ConditionalOnProperty(name = "logiflow.assignment.enabled", havingValue = "true")
public class AssignmentRetry {

    private static final Logger LOG = LoggerFactory.getLogger(AssignmentRetry.class);

    private final AssignmentStore store;
    private final BreakdownStore breakdowns;
    private final AssignmentProposer proposer;
    private final TransactionOperations transactions;
    private final Clock clock;

    public AssignmentRetry(AssignmentStore store, BreakdownStore breakdowns, AssignmentProposer proposer,
                           TransactionOperations transactions, Clock clock) {
        this.store = store;
        this.breakdowns = breakdowns;
        this.proposer = proposer;
        this.transactions = transactions;
        this.clock = clock;
    }

    // One transaction for each delivery, so a failure does not stop the others.
    @Scheduled(initialDelayString = "${logiflow.assignment.retry-interval}",
            fixedDelayString = "${logiflow.assignment.retry-interval}")
    public void retryAll() {
        for (UUID delivery : transactions.execute(status -> breakdowns.abandoned())) {
            try {
                transactions.executeWithoutResult(status -> release(delivery));
            } catch (RuntimeException exception) {
                LOG.warn("Delivery not released after a breakdown: deliveryId={}, error={}",
                        delivery, exception.getClass().getSimpleName());
            }
        }
        List<UUID> waiting = transactions.execute(status -> store.waiting(clock.instant()));
        for (UUID delivery : waiting) {
            try {
                boolean proposed = Boolean.TRUE.equals(transactions.execute(status -> retry(delivery)));
                if (proposed) {
                    LOG.info("Driver found after a new attempt: deliveryId={}", delivery);
                }
            } catch (RuntimeException exception) {
                LOG.warn("New assignment attempt failed: deliveryId={}, error={}",
                        delivery, exception.getClass().getSimpleName());
            }
        }
    }

    private void release(UUID delivery) {
        store.lock(delivery);
        if (!store.hasFuture(delivery)) store.release(delivery, clock.instant());
    }

    // A cancellation or another instance may have won since the list was read.
    private boolean retry(UUID delivery) {
        store.lock(delivery);
        if (store.hasFuture(delivery)) return false;
        return store.pending(delivery)
                .map(p -> proposer.propose(delivery, p.correlation(), p.job()))
                .orElse(false);
    }
}

package com.logiflow.driver.infrastructure.messaging.assignment;

import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.domain.service.assignment.DriverSelection;
import com.logiflow.driver.infrastructure.messaging.AssignmentPublisher;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore.Replaced;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

// Called with the delivery locked, for a new delivery and for each new attempt.
@Component
public class AssignmentProposer {

    // After a breakdown, a late delivery is better than none. The smallest delay wins.
    // The limit concerns this delivery only: a driver whose other stops would be late is refused.
    private static final List<Duration> DELAYS =
            List.of(Duration.ZERO, Duration.ofHours(1), Duration.ofHours(4));

    private final AssignmentStore store;
    private final DriverSelection selection;
    private final AssignmentPublisher publisher;
    private final Clock clock;

    public AssignmentProposer(AssignmentStore store, DriverSelection selection,
                              AssignmentPublisher publisher, Clock clock) {
        this.store = store;
        this.selection = selection;
        this.publisher = publisher;
        this.clock = clock;
    }

    // Returns false when no driver can take the delivery: it stays pending.
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean propose(UUID delivery, UUID correlation, DeliveryJob job) {
        var replaced = store.replaced(delivery);
        if (replaced.isPresent()) {
            return replace(delivery, correlation, job, replaced.get());
        }
        var candidates = store.candidates(job);
        var now = clock.instant();
        var driver = selection.select(job, candidates, now);
        driver.ifPresent(id -> {
            var route = store.route(id, job.routeDate(), null);
            store.reserve(delivery, route.id());
            publisher.propose(delivery, correlation, id, route.id(), now);
        });
        return driver.isPresent();
    }

    private boolean replace(UUID delivery, UUID correlation, DeliveryJob job, Replaced replaced) {
        var now = clock.instant();
        boolean transfer = replaced.meetingPoint() != null;
        var searched = transfer ? job.from(replaced.meetingPoint(), now) : job;
        var candidates = store.candidates(searched).stream()
                .filter(candidate -> !candidate.driver().id().equals(replaced.driver())).toList();
        for (Duration delay : DELAYS) {
            var driver = selection.select(
                    delay.isZero() ? searched : searched.lateBy(delay, now), candidates, now);
            if (driver.isEmpty()) continue;
            if (transfer) {
                // The driver in charge does not change yet: there is nothing to propose.
                store.receive(delivery, driver.get(), searched, now);
                publisher.transferPlanned(delivery, store.lock(delivery), correlation, replaced.driver(),
                        replaced.route(), driver.get(),
                        store.route(driver.get(), searched.routeDate(), null).id(), now);
            } else {
                var route = store.route(driver.get(), job.routeDate(), null);
                store.reserve(delivery, route.id());
                publisher.proposeReplacement(delivery, store.lock(delivery), correlation,
                        replaced.driver(), replaced.route(), driver.get(), route.id(), now);
            }
            return true;
        }
        if (store.recordNoReplacement(delivery, now)) {
            publisher.replacementNotFound(delivery, store.lock(delivery), correlation,
                    replaced.driver(), replaced.route(), now);
        }
        return false;
    }
}

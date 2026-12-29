package com.logiflow.driver.infrastructure.messaging.assignment;

import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.domain.service.assignment.DriverSelection;
import com.logiflow.driver.infrastructure.messaging.AssignmentPublisher;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

// Called with the delivery locked, for a new delivery and for each new attempt.
@Component
public class AssignmentProposer {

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
}

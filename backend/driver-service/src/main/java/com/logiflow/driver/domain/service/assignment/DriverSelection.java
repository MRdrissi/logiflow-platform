package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.service.planning.PlannedStop;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DriverSelection {

    // Time already taken by a mission of another day's route.
    record Slot(Instant start, Instant end) {}

    // The stops are those of the route of the day. The reserved jobs were proposed
    // for the same route but are not confirmed yet.
    record Candidate(Driver driver, List<PlannedStop> stops, List<DeliveryJob> reserved, List<Slot> otherDays) {
        public Candidate {
            stops = List.copyOf(stops);
            reserved = List.copyOf(reserved);
            otherDays = List.copyOf(otherDays);
        }
    }

    Optional<UUID> select(DeliveryJob job, List<Candidate> candidates, Instant now);
}

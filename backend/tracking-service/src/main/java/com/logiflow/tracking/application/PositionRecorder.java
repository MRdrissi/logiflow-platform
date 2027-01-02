package com.logiflow.tracking.application;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.Tour;
import com.logiflow.tracking.dto.BatchResult;
import com.logiflow.tracking.dto.BatchResult.Reason;
import com.logiflow.tracking.dto.BatchResult.Refusal;
import com.logiflow.tracking.infrastructure.messaging.TrackingEventPublisher;
import com.logiflow.tracking.infrastructure.persistence.TourStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

// The token identifies the driver, so nobody can send a position for another one.
@Service
public class PositionRecorder {

    // The clock of a phone is never exact.
    private static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(1);

    private final TourStore tours;
    private final TrackingEventPublisher events;
    private final TransactionOperations transactions;
    private final Clock clock;

    public PositionRecorder(
            TourStore tours, TrackingEventPublisher events,
            TransactionOperations transactions, Clock clock
    ) {
        this.tours = tours;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    public BatchResult record(String accountId, List<Position> positions) {
        return transactions.execute(status -> {

            // The lock makes two copies of the same batch wait for each other.
            UUID driver = tours.lockAccount(accountId).orElse(null);
            List<Tour> known = driver == null ? List.of() : tours.of(driver);
            Instant now = clock.instant();

            List<Refusal> refused = new ArrayList<>();
            Map<Tour, TreeMap<Instant, Position>> byTour = new HashMap<>();
            int candidates = 0;

            for (Position position : positions) {
                Tour tour = known.stream()
                        .filter(item -> !item.expired(now) && item.covers(position.measuredAt()))
                        .findFirst().orElse(null);
                Reason reason = !position.possible() ? Reason.IMPOSSIBLE_PLACE
                        : position.measuredAt().isAfter(now.plus(CLOCK_TOLERANCE)) ? Reason.MEASURED_IN_FUTURE
                        : tour == null ? Reason.OUTSIDE_TOUR : null;
                if (reason != null) {
                    refused.add(new Refusal(position.measuredAt(), reason));
                    continue;
                }
                candidates++;
                byTour.computeIfAbsent(tour, key -> new TreeMap<>())
                        .putIfAbsent(position.measuredAt(), position);
            }

            int accepted = 0;
            for (var entry : byTour.entrySet()) {
                accepted += save(driver, entry.getKey(), entry.getValue());
            }
            return new BatchResult(accepted, candidates - accepted, refused);
        });
    }

    private int save(UUID driver, Tour tour, TreeMap<Instant, Position> positions) {

        Instant last = tours.lastPosition(tour.id()).map(Position::measuredAt).orElse(Instant.MIN);
        int saved = tours.add(tour.id(), positions);
        Position newest = positions.lastEntry().getValue();

        // Late positions complete the tour without moving the driver back.
        if (tour.endedAt() == null && newest.measuredAt().isAfter(last)) {
            events.positionRecorded(tour.id(), tours.nextVersion(tour.id()), driver, newest);
        }
        return saved;
    }
}

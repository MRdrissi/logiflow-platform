package com.logiflow.tracking.application;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.Tour;
import com.logiflow.tracking.dto.BatchResult;
import com.logiflow.tracking.dto.BatchResult.Reason;
import com.logiflow.tracking.dto.BatchResult.Refusal;
import com.logiflow.tracking.infrastructure.messaging.TrackingEventPublisher;
import com.logiflow.tracking.infrastructure.persistence.TourStore;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PositionRecorderTest {

    private static final Instant NOW = Instant.parse("2027-01-11T10:00:00Z");
    private static final Instant START = NOW.minus(Duration.ofHours(1));
    private static final UUID DRIVER = UUID.randomUUID();

    private final TourStore tours = mock(TourStore.class);
    private final TrackingEventPublisher events = mock(TrackingEventPublisher.class);
    private final PositionRecorder recorder = new PositionRecorder(tours, events,
            TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));

    private static Position at(Instant measuredAt) {
        return at(measuredAt, "34.016", "-6.835");
    }

    private static Position at(Instant measuredAt, String latitude, String longitude) {
        return new Position(measuredAt, new BigDecimal(latitude), new BigDecimal(longitude));
    }

    private Tour tour(Instant interruptedAt, Instant endedAt) {
        Tour tour = new Tour(UUID.randomUUID(), START, interruptedAt, endedAt);
        when(tours.lockAccount("account")).thenReturn(Optional.of(DRIVER));
        when(tours.of(DRIVER)).thenReturn(List.of(tour));
        when(tours.lastPosition(tour.id())).thenReturn(Optional.empty());
        when(tours.add(eq(tour.id()), any())).thenAnswer(
                call -> call.<java.util.SortedMap<?, ?>>getArgument(1).size());
        return tour;
    }

    private Reason refusal(Position position) {
        BatchResult result = recorder.record("account", List.of(position));
        assertEquals(0, result.accepted());
        return result.refused().get(0).reason();
    }

    @Test
    void oneWrongPositionDoesNotBlockTheOthers() {
        Tour tour = tour(null, null);
        Position last = at(NOW);
        when(tours.nextVersion(tour.id())).thenReturn(1);

        BatchResult result = recorder.record("account", List.of(last, last, at(START),
                at(START.minusMillis(1)), at(NOW.plusSeconds(61)), at(NOW, "90.1", "0"), at(NOW, "0", "0")));

        assertEquals(new BatchResult(2, 1, List.of(
                new Refusal(START.minusMillis(1), Reason.OUTSIDE_TOUR),
                new Refusal(NOW.plusSeconds(61), Reason.MEASURED_IN_FUTURE),
                new Refusal(NOW, Reason.IMPOSSIBLE_PLACE),
                new Refusal(NOW, Reason.IMPOSSIBLE_PLACE))), result);
        verify(events).positionRecorded(tour.id(), 1, DRIVER, last);
    }

    @Test
    void aBreakdownFreezesThePosition() {
        Instant breakdown = NOW.minusSeconds(60);
        tour(breakdown, null);
        assertEquals(Reason.OUTSIDE_TOUR, refusal(at(breakdown.plusSeconds(1))));
        assertEquals(1, recorder.record("account", List.of(at(breakdown))).accepted());
    }

    @Test
    void latePositionsAreAcceptedForTwentyFourHours() {
        tour(null, NOW.minus(Duration.ofHours(24)));
        assertEquals(Reason.OUTSIDE_TOUR, refusal(at(NOW)));
        when(tours.of(DRIVER)).thenReturn(List.of(new Tour(UUID.randomUUID(),
                START.minus(Duration.ofDays(2)), null, NOW.minus(Duration.ofHours(25)))));
        assertEquals(Reason.OUTSIDE_TOUR, refusal(at(NOW.minus(Duration.ofHours(26)))));
        verifyNoInteractions(events);
    }

    @Test
    void latePositionsDoNotMoveTheDriverBack() {
        Tour tour = tour(null, null);
        when(tours.lastPosition(tour.id())).thenReturn(Optional.of(at(NOW)));
        assertEquals(1, recorder.record("account", List.of(at(NOW.minusSeconds(10)))).accepted());
        verifyNoInteractions(events);
    }

    @Test
    void anUnknownDriverHasNoTour() {
        when(tours.lockAccount("account")).thenReturn(Optional.empty());
        assertEquals(Reason.OUTSIDE_TOUR, refusal(at(NOW)));
    }
}

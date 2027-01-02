package com.logiflow.tracking.application.live;

import com.logiflow.tracking.domain.model.eta.Place;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;
import com.logiflow.tracking.infrastructure.messaging.TrackingEventPublisher;
import com.logiflow.tracking.infrastructure.persistence.TourStore;
import com.logiflow.tracking.infrastructure.persistence.route.DelayAlertStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DelayAlertsTest {

    private static final Instant END = Instant.parse("2027-01-11T10:30:00Z");
    private static final UUID DELIVERY = UUID.randomUUID();

    private final DelayAlertStore store = mock(DelayAlertStore.class);
    private final TrackingEventPublisher events = mock(TrackingEventPublisher.class);
    private final DelayAlerts alerts = new DelayAlerts(
            mock(TourStore.class), store, events, TransactionOperations.withoutTransaction());
    private final List<String> published = new ArrayList<>();
    private int level;

    @BeforeEach
    void keepTheAlert() {
        when(store.level(DELIVERY, Stop.Type.DROP_OFF)).thenAnswer(call -> level);
        doAnswer(call -> level = call.getArgument(2)).when(store).raise(any(), any(), anyInt());
        doAnswer(call -> level = 0).when(store).lift(any(), any());
        doAnswer(call -> published.add("+" + call.<Arrival>getArgument(3).delayMinutes()))
                .when(events).delayForecast(any(), anyInt(), any(), any(), any(), any());
        doAnswer(call -> published.add("lifted"))
                .when(events).delayResolved(any(), anyInt(), any(), any(), any(), any());
    }

    private void forecast(boolean known, boolean interrupted, int... delays) {
        for (int delay : delays) {
            alerts.check(UUID.randomUUID(), UUID.randomUUID(),
                    List.of(new Stop(DELIVERY, Stop.Type.DROP_OFF, new Place(34, -6.8), END.minusSeconds(1800), END,
                            null, null, interrupted)),
                    List.of(new Arrival(DELIVERY, Stop.Type.DROP_OFF, null,
                            known ? END.plusSeconds(60L * delay) : null, false, delay)), END);
        }
    }

    @Test
    void oneAlertForEachFiveMinutesOfDelay() {
        forecast(true, false, 4, 5, 8, 9, 10, 14, 27, 26);
        assertEquals(List.of("+5", "+10", "+27"), published);
    }

    @Test
    void theAlertIsLiftedOnceTheDriverIsOnTime() {
        forecast(true, false, 8, 3, 5, 0, 0, 6);
        assertEquals(List.of("+8", "lifted", "+6"), published);
    }

    @Test
    void nothingChangesWithoutAReliableArrival() {
        forecast(true, false, 8);
        forecast(false, false, 0);
        forecast(true, true, 0);
        assertEquals(List.of("+8"), published);
    }
}

package com.logiflow.tracking.application.live;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.Tour;
import com.logiflow.tracking.domain.model.eta.Place;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress;
import com.logiflow.tracking.domain.model.eta.TourProgress.Signal;
import com.logiflow.tracking.domain.service.TravelForecast;
import com.logiflow.tracking.infrastructure.persistence.TourStore;
import com.logiflow.tracking.infrastructure.persistence.route.RouteStore;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// The signal of the phone is lost, then comes back.
class LiveTrackingTest {

    private static final Instant MEASURED = Instant.parse("2027-01-11T10:00:00Z");
    private static final UUID DRIVER = UUID.randomUUID();

    private final TourStore tours = mock(TourStore.class);
    private final RouteStore routes = mock(RouteStore.class);
    private final TravelForecast forecast = mock(TravelForecast.class);
    private final DelayAlerts alerts = mock(DelayAlerts.class);
    private final Clock clock = mock(Clock.class);
    private final LiveTracking live = new LiveTracking(tours, routes, forecast, alerts, clock);

    private TourProgress after(int seconds, Instant interruptedAt, Position... track) {
        when(tours.open()).thenReturn(Map.of(DRIVER,
                new Tour(UUID.randomUUID(), MEASURED.minusSeconds(600), interruptedAt, null)));
        when(tours.latestPositions(any(), anyInt())).thenReturn(List.of(track));
        when(routes.remaining(DRIVER)).thenReturn(List.of(new Stop(UUID.randomUUID(), Stop.Type.PICKUP,
                new Place(34, -6.8), MEASURED, MEASURED.plusSeconds(1800), null, null, false)));
        when(forecast.legs(any(), any())).thenReturn(List.of(Duration.ofMinutes(10)));
        when(clock.instant()).thenReturn(MEASURED.plusSeconds(seconds));
        live.refresh();
        return live.of(DRIVER).orElseThrow();
    }

    private static Position position(int seconds) {
        return new Position(MEASURED.plusSeconds(seconds), new BigDecimal("34.01"), new BigDecimal("-6.8"));
    }

    @Test
    void thePositionBecomesOldThenTheArrivalIsRemoved() {
        assertEquals(Signal.LIVE, after(60, null, position(0)).signal());

        var old = after(180, null, position(0));
        assertEquals(Signal.OLD, old.signal());
        assertEquals(MEASURED.plusSeconds(600), old.stops().get(0).estimatedArrivalAt());

        var lost = after(181, null, position(0));
        assertEquals(Signal.LOST, lost.signal());
        assertEquals(position(0), lost.position());
        assertNull(lost.stops().get(0).estimatedArrivalAt());
        verify(alerts, times(2)).check(any(), any(), any(), any(), any());

        var back = after(200, null, position(0), position(200));
        assertEquals(Signal.LIVE, back.signal());
        assertEquals(MEASURED.plusSeconds(800), back.stops().get(0).estimatedArrivalAt());
    }

    @Test
    void nothingIsAnnouncedDuringABreakdownOrBeforeTheFirstPosition() {
        var broken = after(10, MEASURED, position(0));
        assertNull(broken.signal());
        assertEquals(position(0), broken.position());
        assertNull(broken.stops().get(0).estimatedArrivalAt());

        var silent = after(10, null);
        assertEquals(Signal.LOST, silent.signal());
        assertNull(silent.position());
        verifyNoInteractions(alerts);
    }
}

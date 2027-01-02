package com.logiflow.tracking.infrastructure.routing;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Place;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.service.TravelForecast.Trip;
import com.logiflow.tracking.infrastructure.routing.Itinerary.Leg;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RoadTravelForecastTest {

    private static final Instant START = Instant.parse("2027-01-11T10:00:00Z");
    private static final Place FIRST = new Place(34.1, -6.8);
    private static final Place SECOND = new Place(34.2, -6.8);
    private static final UUID TOUR = UUID.randomUUID();

    private final OpenRouteServiceDirections directions = mock(OpenRouteServiceDirections.class);
    private final RoadTravelForecast forecast = new RoadTravelForecast(directions, Runnable::run);

    @BeforeEach
    void aRoadToTheNorth() {
        when(directions.configured()).thenReturn(true);
        when(directions.legs(any())).thenAnswer(call -> {
            List<Place> places = call.getArgument(0);
            List<Leg> legs = new ArrayList<>();
            for (int i = 1; i < places.size(); i++) {
                legs.add(new Leg(places.get(i - 1), places.get(i), 600, places.subList(i - 1, i + 1)));
            }
            return legs;
        });
    }

    private static Position position(String latitude, String longitude, int seconds) {
        return new Position(START.plusSeconds(seconds), new BigDecimal(latitude), new BigDecimal(longitude));
    }

    private static Stop stop(Place place, Integer departed) {
        return new Stop(UUID.randomUUID(), Stop.Type.DROP_OFF, place, START, START.plusSeconds(1800),
                departed == null ? null : START.plusSeconds(departed), null, false);
    }

    private long[] seconds(int now, Integer departed, Position... track) {
        return forecast.legs(new Trip(TOUR, List.of(track), List.of(stop(FIRST, departed), stop(SECOND, null))),
                START.plusSeconds(now)).stream().mapToLong(leg -> leg.toSeconds()).toArray();
    }

    private void requests(int expected) {
        verify(directions, times(expected)).legs(any());
    }

    @Test
    void theArrivalMovesWithoutANewRequest() {
        assertArrayEquals(new long[]{600, 600}, seconds(0, 0, position("34.0", "-6.8", 0)));
        assertArrayEquals(new long[]{300, 600}, seconds(150, 0, position("34.05", "-6.8", 150)));
        assertArrayEquals(new long[]{60, 600}, seconds(290, 0, position("34.09", "-6.8", 290)));
        requests(1);
    }

    @Test
    void aNewItineraryIsAskedAfterFiveMinutes() {
        seconds(0, 0, position("34.0", "-6.8", 0));
        seconds(299, 0, position("34.05", "-6.8", 299));
        requests(1);
        seconds(300, 0, position("34.05", "-6.8", 300));
        requests(2);
    }

    @Test
    void aNewItineraryIsAskedAfterThreePositionsAwayFromTheRoad() {
        seconds(0, 0, position("34.0", "-6.8", 0));
        // About 180 meters to the west, then 90.
        seconds(80, 0, position("34.01", "-6.802", 60), position("34.01", "-6.801", 70), position("34.01", "-6.802", 80));
        requests(1);
        seconds(90, 0, position("34.01", "-6.802", 70), position("34.01", "-6.802", 80), position("34.01", "-6.802", 90));
        requests(2);
    }

    @Test
    void aDepartureAsksForAnItineraryButNeverTwiceInAMinute() {
        seconds(0, null, position("34.0", "-6.8", 0));
        seconds(59, 10, position("34.0", "-6.8", 59));
        requests(1);
        seconds(60, 10, position("34.0", "-6.8", 60));
        requests(2);
    }

    @Test
    void withoutTheProviderTheDistanceIsApproximated() {
        doThrow(new IllegalStateException()).when(directions).legs(any());
        long[] seconds = seconds(0, 0, position("34.0", "-6.8", 0));
        // 11.1 km in a straight line, 1.3 times longer by road, at 30 km/h.
        assertEquals(1735, seconds[0], 2);
        seconds(30, 0, position("34.0", "-6.8", 30));
        requests(1);
    }

    @Test
    void theAnswerOfTheProviderIsReadLegByLeg() {
        var places = List.of(new Place(38.5, -120.2), new Place(40.7, -120.95), new Place(43.252, -126.453));
        var legs = OpenRouteServiceDirections.read(JsonMapper.builder().build().readTree("""
                {"routes": [{"geometry": "_p~iF~ps|U_ulLnnqC_mqNvxq`@", "way_points": [0, 1, 2],
                  "segments": [{"distance": 10, "duration": 100}, {"distance": 20, "duration": 200}]}]}
                """), places);
        assertEquals(new Leg(places.get(1), places.get(2), 300, places.subList(1, 3)), legs.get(1));
        assertThrows(IllegalStateException.class, () -> OpenRouteServiceDirections.read(null, places));
    }
}

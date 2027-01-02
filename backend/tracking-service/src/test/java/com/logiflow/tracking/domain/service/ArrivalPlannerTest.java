package com.logiflow.tracking.domain.service;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Place;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.Stop.Type;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ArrivalPlannerTest {

    private static final Instant NOW = at("10:00");

    private static Instant at(String time) {
        return Instant.parse("2027-01-11T" + time + ":00Z");
    }

    private static Stop stop(Type type, String start, String end, Instant reachedAt, boolean interrupted) {
        return new Stop(UUID.randomUUID(), type, new Place(34, -6.8), at(start), at(end), null, reachedAt, interrupted);
    }

    private static List<Arrival> plan(List<Stop> stops, int... minutes) {
        var legs = java.util.Arrays.stream(minutes).mapToObj(Duration::ofMinutes).toList();
        var position = new Position(NOW, new BigDecimal("34"), new BigDecimal("-6.9"));
        return ArrivalPlanner.plan(stops, legs, position, NOW);
    }

    @Test
    void theDelayIsCountedFromTheEndOfTheWindow() {
        // The example of the user story: end at 10:30, arrival at 10:38.
        var stop = stop(Type.DROP_OFF, "10:00", "10:30", null, false);
        assertEquals(new Arrival(stop.deliveryId(), Type.DROP_OFF, null, at("10:38"), false, 8),
                plan(List.of(stop), 38).get(0));
        assertEquals(0, plan(List.of(stop), 30).get(0).delayMinutes());
    }

    @Test
    void eachStopWaitsForThePreviousOne() {
        var arrivals = plan(List.of(
                stop(Type.PICKUP, "10:30", "11:00", null, false),
                stop(Type.DROP_OFF, "10:30", "10:40", null, false)), 10, 20);
        // Early: the driver waits for the opening, then needs five minutes at the stop.
        assertTrue(arrivals.get(0).early());
        assertEquals(at("10:30"), arrivals.get(0).estimatedArrivalAt());
        assertEquals(at("10:55"), arrivals.get(1).estimatedArrivalAt());
        assertEquals(15, arrivals.get(1).delayMinutes());
    }

    @Test
    void aReachedStopHasNoForecast() {
        var arrivals = plan(List.of(
                stop(Type.PICKUP, "09:30", "10:00", at("09:58"), false),
                stop(Type.DROP_OFF, "10:00", "10:30", null, false)), 0, 10);
        assertNull(arrivals.get(0).estimatedArrivalAt());
        assertEquals(at("10:13"), arrivals.get(1).estimatedArrivalAt());
    }

    @Test
    void aReturnOrAMeetingIsNeverLate() {
        for (var arrival : plan(List.of(stop(Type.RETURN, "09:00", "09:30", null, false),
                stop(Type.PICKUP, "09:00", "09:30", null, true)), 10, 10)) {
            assertEquals(0, arrival.delayMinutes());
        }
    }
}

package com.logiflow.driver.domain.service.planning;

import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.planning.RoutePlanner.Plan;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Leg;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Travel;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// Places on a line: one unit is one kilometer and one minute.
class RoutePlannerTest {

    private static final Instant NINE = Instant.parse("2027-01-11T09:00:00Z");
    private static final Position DEPOT = at(0);
    private static final Travel TRAVEL = (from, to) -> {
        double km = Math.abs(from.longitude().subtract(to.longitude()).doubleValue());
        return new Leg(km, (long) (km * 60));
    };

    private static Position at(int km) {
        return new Position(BigDecimal.ZERO, BigDecimal.valueOf(km));
    }

    private static Instant minute(int minutes) {
        return NINE.plusSeconds(minutes * 60L);
    }

    private static List<PlannedStop> job(String id, int from, int to, int start, int end, String kg, String m3) {
        return List.of(stop(id, StopType.PICKUP, from, start, end, kg, m3),
                stop(id, StopType.DROP_OFF, to, start, end, kg, m3));
    }

    private static PlannedStop stop(String id, StopType type, int km, int start, int end, String kg, String m3) {
        return new PlannedStop(id, type, at(km), minute(start), minute(end),
                new BigDecimal(kg), new BigDecimal(m3), null, null);
    }

    private static Plan insert(List<PlannedStop> stops, List<PlannedStop> added) {
        return RoutePlanner.insert(DEPOT, stops, added, TRAVEL, NINE);
    }

    private static String order(Plan plan) {
        return String.join(" ", plan.stops().stream()
                .map(s -> (s.type() == StopType.PICKUP ? "+" : "-") + s.mission()).toList());
    }

    @Test
    void sharesTheTripWhenBothParcelsFit() {
        var plan = insert(job("A", 10, 30, 0, 600, "200", "1"), job("B", 12, 28, 0, 600, "300", "2"));

        assertEquals("+A +B -B -A", order(plan));
        assertFalse(plan.overloaded());
        assertEquals(0, plan.lateSeconds());
        assertEquals(30 * 60, plan.travelSeconds());
        assertEquals(List.of(10.0, 2.0, 16.0, 2.0), plan.visits().stream().map(v -> v.kilometers()).toList());
    }

    @Test
    void aNewAttemptWaitsWhileTheOtherStopsAreDone() {
        var others = job("B", 12, 28, 0, 600, "1", "1");
        // A is possible again from minute 120, at the place where the driver already is.
        var plan = RoutePlanner.reschedule(DEPOT, others,
                List.of(stop("A", StopType.DROP_OFF, 1, 120, 360, "1", "1")), TRAVEL, NINE);
        assertEquals("+B -B -A", order(plan));
    }

    @Test
    void aReturnTakesThePlaceOnTheWay() {
        // The driver goes on towards 28 and passes the sender, at 20, on the way.
        var others = job("B", 12, 28, 0, 600, "1", "1");
        var plan = RoutePlanner.insert(DEPOT, others,
                List.of(stop("A", StopType.RETURN, 20, 0, 900, "1", "1")), TRAVEL, NINE);
        assertEquals("+B -A -B", order(plan));
    }

    @Test
    void weightAndVolumeAreCheckedBetweenStops() {
        var first = job("A", 10, 30, 0, 600, "200", "1");
        // Each parcel fits alone, so they are carried one after the other.
        for (var second : List.of(job("B", 12, 28, 0, 600, "300.001", "1"),
                job("B", 12, 28, 0, 600, "1", "2.000001"))) {
            var plan = insert(first, second);
            assertFalse(plan.overloaded());
            assertTrue(List.of("+A -A +B -B", "+B -B +A -A").contains(order(plan)), order(plan));
        }
        assertTrue(insert(List.of(), job("B", 12, 28, 0, 600, "500.001", "1")).overloaded());
        assertFalse(insert(List.of(), job("B", 12, 28, 0, 600, "500", "3")).overloaded());
    }

    @Test
    void arrivalsIncludeTravelServiceAndWaiting() {
        var plan = insert(List.of(), List.of(
                stop("A", StopType.PICKUP, 10, 30, 60, "1", "1"),
                stop("A", StopType.DROP_OFF, 20, 0, 50, "1", "1")));

        // The pickup opens at minute 30, then 5 minutes of service and 10 of road.
        assertEquals(List.of(minute(30), minute(45)), plan.visits().stream().map(v -> v.arrivalAt()).toList());
        assertEquals(minute(50), plan.finishAt());
        assertEquals(0, plan.lateSeconds());
    }

    @Test
    void anImpossibleWindowIsReportedAsLate() {
        var plan = insert(List.of(), job("A", 10, 20, 0, 29, "1", "1"));
        // Service ends at minutes 15 and 30.
        assertEquals(60, plan.lateSeconds());
    }

    @Test
    void windowsWinOverTheShortestTrip() {
        var plan = insert(job("A", 10, 30, 300, 400, "1", "1"), job("B", 29, 11, 0, 100, "1", "1"));
        assertEquals("+B -B +A -A", order(plan));
        assertEquals(0, plan.lateSeconds());
    }

    @Test
    void completedStopsStayFirstAndSetTheStartingPoint() {
        var stops = new ArrayList<>(job("A", 10, 30, 0, 600, "400", "1"));
        var p = stops.get(0);
        stops.set(0, new PlannedStop(p.mission(), p.type(), p.position(), p.startAt(), p.endAt(),
                p.weightKg(), p.volumeM3(), null, minute(20)));

        // B is close to the depot, but the driver already left it with 400 kg on board.
        var plan = insert(stops, job("B", 1, 2, 0, 600, "200", "1"));
        assertEquals("+A -A +B -B", order(plan));
        assertEquals(3, plan.visits().size());
        assertEquals(minute(40), plan.visits().get(0).arrivalAt());
        assertEquals(20.0, plan.visits().get(0).kilometers());
        assertFalse(plan.overloaded());
    }

    @Test
    void nothingIsInsertedBeforeAPickupTheDriverHasLeftFor() {
        var stops = new ArrayList<>(job("A", 10, 30, 0, 600, "1", "1"));
        // Without the departure, B would come first.
        assertEquals("+B -B +A -A", order(insert(stops, job("B", 1, 2, 0, 600, "1", "1"))));

        var p = stops.get(0);
        stops.set(0, new PlannedStop(p.mission(), p.type(), p.position(), p.startAt(), p.endAt(),
                p.weightKg(), p.volumeM3(), minute(-4), null));
        var plan = insert(stops, job("B", 1, 2, 0, 600, "1", "1"));
        assertEquals("A", plan.stops().get(0).mission());
        // Ten minutes of road, four of them already done.
        assertEquals(minute(6), plan.visits().get(0).arrivalAt());
    }
}

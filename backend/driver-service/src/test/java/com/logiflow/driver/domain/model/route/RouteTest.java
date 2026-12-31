package com.logiflow.driver.domain.model.route;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static com.logiflow.driver.domain.model.route.StopType.*;
import static org.junit.jupiter.api.Assertions.*;

class RouteTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    // Two deliveries interleaved: pickup A, pickup B, drop-off B, drop-off A.
    private static Route completed(int count) {
        return new Route("RT-038", MISSION.route().date(), 1, List.of(
                stop(1, PICKUP, A, count), stop(2, PICKUP, B, count),
                stop(3, DROP_OFF, B, count), stop(4, DROP_OFF, A, count)));
    }

    private static RouteStop stop(int rank, StopType type, UUID delivery, int completed) {
        return new RouteStop(rank, type, delivery, "LF-1", MISSION.pickup(),
                new BigDecimal("2.5"), new BigDecimal("0.012"), true,
                new BigDecimal(rank), null, rank <= completed ? NOW : null);
    }

    @Test
    void allowsOnlyTheFirstStopNotCompleted() {
        assertEquals(1, completed(0).nextStop().orElseThrow().rank());
        assertEquals(3, completed(2).nextStop().orElseThrow().rank());
        assertTrue(completed(4).nextStop().isEmpty());
    }

    @Test
    void recognizesTheNextPickup() {
        assertTrue(completed(0).nextIsPickupOf(A));
        assertFalse(completed(0).nextIsPickupOf(B));
        assertTrue(completed(1).nextIsPickupOf(B));
        // The next stop of B is its drop-off.
        assertFalse(completed(2).nextIsPickupOf(B));
        assertFalse(completed(4).nextIsPickupOf(A));
    }

    @Test
    void measuresTheProgress() {
        assertEquals(2, completed(2).completedStops());
        assertEquals(new BigDecimal("10"), completed(0).remainingDistanceKm());
        assertEquals(new BigDecimal("7"), completed(2).remainingDistanceKm());
        assertEquals(BigDecimal.ZERO, completed(4).remainingDistanceKm());
    }

    @Test
    void countsOnlyTheParcelsOnBoard() {
        assertEquals(List.of(), onBoard(0));
        assertEquals(List.of(A, B), onBoard(2));
        assertEquals(List.of(A), onBoard(3));
        assertEquals(List.of(), onBoard(4));
    }

    @Test
    void hidesTheAddressesOfTheEndedDeliveriesAfterTheDay() {
        var day = MISSION.route().date();
        assertEquals(completed(4), completed(4).asSeenOn(day));

        // B was delivered, A is still on board.
        assertEquals(List.of(A, A), completed(3).asSeenOn(day.plusDays(1)).stops().stream()
                .filter(stop -> stop.place().address().street() != null)
                .map(RouteStop::deliveryId).toList());
        assertTrue(completed(4).asSeenOn(day.plusDays(1)).stops().stream().allMatch(stop ->
                stop.place().address().street() == null && stop.place().address().latitude() == null
                        && "Rabat".equals(stop.place().address().city())));
    }

    private static List<UUID> onBoard(int completed) {
        return completed(completed).parcelsOnBoard().stream()
                .map(RouteStop::deliveryId).toList();
    }
}

package com.logiflow.driver.infrastructure.persistence;

import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.domain.service.planning.PlannedStop;
import com.logiflow.driver.domain.service.planning.RoutePlanner;
import com.logiflow.driver.domain.service.planning.RoutePlanner.Plan;
import com.logiflow.driver.domain.service.planning.TravelEstimator;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Travel;
import com.logiflow.driver.infrastructure.messaging.tracking.RoutePublisher;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Keeps ROUTE_STOPS in line with the current missions of a route.
// The rows of completed stops are never rewritten.
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class RouteStopWriter {

    private static final String SELECT = """
            SELECT s.MISSION_ID, s.STOP_TYPE, s.COMPLETED_AT, m.PARCEL_WEIGHT_KG, m.PARCEL_VOLUME_M3,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN
                    COALESCE(m.PICKUP_STARTED_AT, m.PICKUP_REQUESTED_AT)
                    WHEN 'RETURN' THEN COALESCE(m.RETURN_STARTED_AT, m.RETURN_REQUESTED_AT)
                    ELSE COALESCE(m.DROP_OFF_STARTED_AT, m.DROP_OFF_REQUESTED_AT) END AS DEPARTED_AT,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_START_AT WHEN 'RETURN' THEN m.RETURN_REQUIRED_AT
                    ELSE m.DESTINATION_START_AT END AS START_AT,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_END_AT ELSE m.DESTINATION_END_AT END AS END_AT,
                m.NEXT_ATTEMPT_AT,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_LATITUDE WHEN 'RETURN' THEN m.RETURN_LATITUDE
                    ELSE m.DESTINATION_LATITUDE END AS LATITUDE,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_LONGITUDE WHEN 'RETURN' THEN m.RETURN_LONGITUDE
                    ELSE m.DESTINATION_LONGITUDE END AS LONGITUDE
            FROM ROUTES r JOIN ROUTE_STOPS s ON s.ROUTE_REFERENCE = r.ROUTE_REFERENCE
            JOIN MISSIONS m ON m.MISSION_ID = s.MISSION_ID
            WHERE %s
            ORDER BY s.STOP_RANK
            """;

    private static final Duration RETRY_WINDOW = Duration.ofHours(4);

    private final JdbcTemplate jdbc;
    private final TravelEstimator travelEstimator;
    private final RoutePublisher publisher;
    private final Clock clock;

    RouteStopWriter(JdbcTemplate jdbc, TravelEstimator travelEstimator, RoutePublisher publisher, Clock clock) {
        this.jdbc = jdbc;
        this.travelEstimator = travelEstimator;
        this.publisher = publisher;
        this.clock = clock;
    }

    List<PlannedStop> of(UUID driver, LocalDate day) {
        return stops("r.DRIVER_ID = ? AND r.ROUTE_DATE = ?", driver.toString(), Date.valueOf(day));
    }

    // The mission is already confirmed: it takes the best place even if a window is missed.
    void add(String reference, List<PlannedStop> added) {
        lock(reference);
        var stops = stops("r.ROUTE_REFERENCE = ?", reference);
        var depot = depot(reference);
        replace(reference, RoutePlanner.insert(
                depot, stops, added, travel(depot, stops, added), clock.instant()));
    }

    void remove(String reference, UUID mission) {
        lock(reference);
        int removed = jdbc.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE = ? AND MISSION_ID = ?",
                reference, mission.toString());
        if (removed > 0) {
            schedule(reference);
        }
    }

    // Same stops in the same order, with new arrival times.
    void refresh(String reference) {
        lock(reference);
        schedule(reference);
    }

    // At the recipient, or at the sender when the parcel goes back.
    Instant estimatedArrival(UUID mission) {
        return jdbc.queryForObject("""
                SELECT ESTIMATED_ARRIVAL_AT FROM ROUTE_STOPS WHERE MISSION_ID = ? AND STOP_TYPE <> 'PICKUP'
                """, (rs, n) -> instant(rs, "ESTIMATED_ARRIVAL_AT"), mission.toString());
    }

    void complete(String reference, UUID mission, StopType type, Instant at) {
        lock(reference);
        int completed = jdbc.update("""
                UPDATE ROUTE_STOPS SET COMPLETED_AT = ?
                WHERE ROUTE_REFERENCE = ? AND MISSION_ID = ? AND STOP_TYPE = ? AND COMPLETED_AT IS NULL
                """, at.atOffset(ZoneOffset.UTC), reference, mission.toString(), type.name());
        if (completed != 1) throw new IllegalStateException("The stop is not waiting in the route");
        increaseVersion(reference);
    }

    boolean isCompleted(UUID mission, StopType type) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM ROUTE_STOPS
                WHERE MISSION_ID = ? AND STOP_TYPE = ? AND COMPLETED_AT IS NOT NULL
                """, Integer.class, mission.toString(), type.name()) > 0;
    }

    // The route was started and none of its stops remains. A mission without another
    // attempt keeps it open: the system must still close it or return the parcel.
    boolean ended(String reference) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM ROUTES r WHERE r.ROUTE_REFERENCE = ?
                  AND EXISTS (SELECT 1 FROM ROUTE_STOPS s
                      WHERE s.ROUTE_REFERENCE = r.ROUTE_REFERENCE AND s.COMPLETED_AT IS NOT NULL)
                  AND NOT EXISTS (SELECT 1 FROM ROUTE_STOPS s
                      WHERE s.ROUTE_REFERENCE = r.ROUTE_REFERENCE AND s.COMPLETED_AT IS NULL)
                  AND NOT EXISTS (SELECT 1 FROM MISSIONS m
                      WHERE m.ROUTE_REFERENCE = r.ROUTE_REFERENCE AND m.STATUS = 'ACKNOWLEDGED'
                        AND m.FAILED_ATTEMPTS > 0 AND m.NEXT_ATTEMPT_AT IS NULL)
                """, Integer.class, reference) > 0;
    }

    // The driver has executed a stop or has left for one.
    boolean started(String reference) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM ROUTES r WHERE r.ROUTE_REFERENCE = ?
                  AND (EXISTS (SELECT 1 FROM ROUTE_STOPS s
                          WHERE s.ROUTE_REFERENCE = r.ROUTE_REFERENCE AND s.COMPLETED_AT IS NOT NULL)
                      OR EXISTS (SELECT 1 FROM MISSIONS m
                          WHERE m.ROUTE_REFERENCE = r.ROUTE_REFERENCE AND m.STATUS = 'ACKNOWLEDGED'
                            AND m.PICKUP_REQUESTED_AT IS NOT NULL))
                """, Integer.class, reference) > 0;
    }

    // Plans the remaining stops of the mission again, from its next attempt. Returns false,
    // without any change, when they cannot all be reached before the limit.
    boolean reschedule(String reference, UUID mission, Instant limit) {
        lock(reference);
        var all = stops("r.ROUTE_REFERENCE = ?", reference);
        var retried = all.stream().filter(stop -> remains(stop, mission)).toList();
        var others = all.stream().filter(stop -> !remains(stop, mission)).toList();
        var depot = depot(reference);
        Plan plan = RoutePlanner.reschedule(depot, others, retried, travel(depot, all, List.of()), clock.instant());
        if (plan.visits().stream().anyMatch(visit -> retried.contains(visit.stop())
                && !visit.arrivalAt().isBefore(limit))) {
            return false;
        }
        replace(reference, plan);
        return true;
    }

    // The return replaces what remains of the mission, where it costs the least travel
    // without making the other stops late.
    void addReturn(String reference, UUID mission, PlannedStop stop) {
        lock(reference);
        deleteRemaining(reference, mission);
        var stops = stops("r.ROUTE_REFERENCE = ?", reference);
        var added = List.of(stop);
        var depot = depot(reference);
        replace(reference, RoutePlanner.insert(
                depot, stops, added, travel(depot, stops, added), clock.instant()));
    }

    // What remains of the mission leaves the route. A collected parcel stays on board.
    void suspend(String reference, UUID mission) {
        lock(reference);
        deleteRemaining(reference, mission);
        schedule(reference);
    }

    private void schedule(String reference) {
        var stops = stops("r.ROUTE_REFERENCE = ?", reference);
        var depot = depot(reference);
        replace(reference, RoutePlanner.schedule(
                depot, stops, travel(depot, stops, List.of()), clock.instant()));
    }

    private void deleteRemaining(String reference, UUID mission) {
        jdbc.update("""
                DELETE FROM ROUTE_STOPS
                WHERE ROUTE_REFERENCE = ? AND MISSION_ID = ? AND COMPLETED_AT IS NULL
                """, reference, mission.toString());
    }

    private static boolean remains(PlannedStop stop, UUID mission) {
        return stop.completedAt() == null && stop.mission().equals(mission.toString());
    }

    // Every change of the stops ends here, so the tracking service knows all of them.
    private void increaseVersion(String reference) {
        jdbc.update("UPDATE ROUTES SET ROUTE_VERSION = ROUTE_VERSION + 1 WHERE ROUTE_REFERENCE = ?", reference);
        Map<String, UUID> deliveries = new HashMap<>();
        jdbc.query("SELECT MISSION_ID, DELIVERY_ID FROM MISSIONS WHERE ROUTE_REFERENCE = ?",
                (RowCallbackHandler) rs -> deliveries.put(rs.getString(1), UUID.fromString(rs.getString(2))),
                reference);
        var route = stops("r.ROUTE_REFERENCE = ?", reference).stream()
                .map(stop -> new RoutePublisher.Stop(deliveries.get(stop.mission()), stop.type(),
                        stop.position().latitude(), stop.position().longitude(),
                        stop.startAt(), stop.endAt(), stop.completedAt()))
                .toList();
        jdbc.query("SELECT ROUTE_ID, ROUTE_VERSION, DRIVER_ID, ROUTE_DATE FROM ROUTES WHERE ROUTE_REFERENCE = ?",
                (RowCallbackHandler) rs -> publisher.updated(UUID.fromString(rs.getString(1)), rs.getInt(2),
                        new RoutePublisher.Route(UUID.fromString(rs.getString(3)),
                                rs.getDate(4).toLocalDate(), route), clock.instant()),
                reference);
    }

    private void lock(String reference) {
        jdbc.queryForObject("SELECT ROUTE_VERSION FROM ROUTES WHERE ROUTE_REFERENCE = ? FOR UPDATE",
                Integer.class, reference);
    }

    private Position depot(String reference) {
        return jdbc.queryForObject("""
                SELECT p.LATITUDE, p.LONGITUDE FROM ROUTES r
                JOIN DRIVERS d ON d.DRIVER_ID = r.DRIVER_ID JOIN DEPOTS p ON p.CODE = d.DEPOT_CODE
                WHERE r.ROUTE_REFERENCE = ?
                """, (rs, n) -> new Position(rs.getBigDecimal(1), rs.getBigDecimal(2)), reference);
    }

    private Travel travel(Position depot, List<PlannedStop> stops, List<PlannedStop> added) {
        var positions = new ArrayList<>(List.of(depot));
        stops.forEach(stop -> positions.add(stop.position()));
        added.forEach(stop -> positions.add(stop.position()));
        return travelEstimator.estimate(positions);
    }

    private List<PlannedStop> stops(String condition, Object... arguments) {
        return jdbc.query(SELECT.formatted(condition), (rs, n) -> {
            Instant start = instant(rs, "START_AT");
            StopType type = StopType.valueOf(rs.getString("STOP_TYPE"));
            // The sender may be visited until the end of the day.
            Instant end = type == StopType.RETURN ? DeliveryJob.endOfDay(start) : instant(rs, "END_AT");
            Instant retry = instant(rs, "NEXT_ATTEMPT_AT");
            if (retry != null) {
                // The window was missed: the new attempt has its own.
                start = later(start, retry);
                end = later(end, retry.plus(RETRY_WINDOW));
            }
            return new PlannedStop(
                    rs.getString("MISSION_ID"), type,
                    new Position(rs.getBigDecimal("LATITUDE"), rs.getBigDecimal("LONGITUDE")),
                    start, end,
                    rs.getBigDecimal("PARCEL_WEIGHT_KG"), rs.getBigDecimal("PARCEL_VOLUME_M3"),
                    instant(rs, "DEPARTED_AT"), instant(rs, "COMPLETED_AT"));
        }, arguments);
    }

    private static Instant later(Instant a, Instant b) {
        return a.isBefore(b) ? b : a;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private void replace(String reference, Plan plan) {
        jdbc.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE = ? AND COMPLETED_AT IS NULL", reference);
        int rank = jdbc.queryForObject(
                "SELECT NVL(MAX(STOP_RANK), 0) FROM ROUTE_STOPS WHERE ROUTE_REFERENCE = ?",
                Integer.class, reference);
        for (var visit : plan.visits()) {
            jdbc.update("""
                    INSERT INTO ROUTE_STOPS (
                        ROUTE_REFERENCE, STOP_RANK, STOP_TYPE, MISSION_ID, DISTANCE_KM, ESTIMATED_ARRIVAL_AT
                    ) VALUES (?, ?, ?, ?, ?, ?)
                    """, reference, ++rank, visit.stop().type().name(), visit.stop().mission(),
                    BigDecimal.valueOf(visit.kilometers()).setScale(2, RoundingMode.HALF_UP),
                    visit.arrivalAt().atOffset(ZoneOffset.UTC));
        }
        increaseVersion(reference);
    }
}

package com.logiflow.driver.infrastructure.persistence;

import com.logiflow.driver.domain.service.assignment.DriverSelection.Position;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Keeps ROUTE_STOPS in line with the current missions of a route.
// The drop-off directly follows its pickup until SDA-149 optimizes the order.
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class RouteStopWriter {

    private static final String SELECT = """
            SELECT s.MISSION_ID, s.STOP_TYPE, s.ESTIMATED_ARRIVAL_AT, s.COMPLETED_AT,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_START_AT ELSE m.DESTINATION_START_AT END AS START_AT,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_LATITUDE ELSE m.DESTINATION_LATITUDE END AS LATITUDE,
                CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_LONGITUDE ELSE m.DESTINATION_LONGITUDE END AS LONGITUDE
            FROM ROUTE_STOPS s JOIN MISSIONS m ON m.MISSION_ID = s.MISSION_ID
            WHERE s.ROUTE_REFERENCE = ?
            ORDER BY s.STOP_RANK
            """;

    private final JdbcTemplate jdbc;

    RouteStopWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record PlannedStop(
            String mission, String type, OffsetDateTime startAt, Position position,
            OffsetDateTime estimatedArrivalAt, OffsetDateTime completedAt
    ) {}

    void add(String reference, UUID mission) {
        lock(reference);
        var stops = stops(reference);
        var added = jdbc.queryForObject("""
                SELECT PICKUP_START_AT, PICKUP_LATITUDE, PICKUP_LONGITUDE,
                    DESTINATION_START_AT, DESTINATION_LATITUDE, DESTINATION_LONGITUDE
                FROM MISSIONS WHERE MISSION_ID = ?
                """, (rs, n) -> List.of(
                        new PlannedStop(mission.toString(), "PICKUP", rs.getObject(1, OffsetDateTime.class),
                                new Position(rs.getBigDecimal(2), rs.getBigDecimal(3)), null, null),
                        new PlannedStop(mission.toString(), "DROP_OFF", rs.getObject(4, OffsetDateTime.class),
                                new Position(rs.getBigDecimal(5), rs.getBigDecimal(6)), null, null)),
                mission.toString());

        int index = 0;
        while (index < stops.size() && !startsAfter(stops.get(index), added.get(0))) {
            index++;
        }
        stops.addAll(index, added);
        replace(reference, stops);
    }

    void remove(String reference, UUID mission) {
        lock(reference);
        var stops = stops(reference);
        if (stops.removeIf(stop -> stop.mission().equals(mission.toString()))) {
            replace(reference, stops);
        }
    }

    // Only before a pickup: a pickup and its drop-off are never separated here.
    private static boolean startsAfter(PlannedStop stop, PlannedStop pickup) {
        return stop.completedAt() == null && stop.type().equals("PICKUP")
                && stop.startAt().isAfter(pickup.startAt());
    }

    private void lock(String reference) {
        jdbc.queryForObject("SELECT ROUTE_VERSION FROM ROUTES WHERE ROUTE_REFERENCE = ? FOR UPDATE",
                Integer.class, reference);
    }

    private List<PlannedStop> stops(String reference) {
        return new ArrayList<>(jdbc.query(SELECT, (rs, n) -> new PlannedStop(
                rs.getString("MISSION_ID"), rs.getString("STOP_TYPE"),
                rs.getObject("START_AT", OffsetDateTime.class),
                new Position(rs.getBigDecimal("LATITUDE"), rs.getBigDecimal("LONGITUDE")),
                rs.getObject("ESTIMATED_ARRIVAL_AT", OffsetDateTime.class),
                rs.getObject("COMPLETED_AT", OffsetDateTime.class)), reference));
    }

    // The ranks and the distances after the change depend on every previous stop.
    private void replace(String reference, List<PlannedStop> stops) {
        Position from = jdbc.queryForObject("""
                SELECT p.LATITUDE, p.LONGITUDE FROM ROUTES r
                JOIN DRIVERS d ON d.DRIVER_ID = r.DRIVER_ID JOIN DEPOTS p ON p.CODE = d.DEPOT_CODE
                WHERE r.ROUTE_REFERENCE = ?
                """, (rs, n) -> new Position(rs.getBigDecimal(1), rs.getBigDecimal(2)), reference);

        jdbc.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE = ?", reference);
        int rank = 1;
        for (var stop : stops) {
            // Straight line until SDA-149 provides the road distance.
            var distance = BigDecimal.valueOf(from.kilometersTo(stop.position()))
                    .setScale(2, RoundingMode.HALF_UP);
            jdbc.update("""
                    INSERT INTO ROUTE_STOPS (
                        ROUTE_REFERENCE, STOP_RANK, STOP_TYPE, MISSION_ID,
                        DISTANCE_KM, ESTIMATED_ARRIVAL_AT, COMPLETED_AT
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, reference, rank++, stop.type(), stop.mission(),
                    distance, stop.estimatedArrivalAt(), stop.completedAt());
            from = stop.position();
        }
        jdbc.update("UPDATE ROUTES SET ROUTE_VERSION = ROUTE_VERSION + 1 WHERE ROUTE_REFERENCE = ?", reference);
    }
}

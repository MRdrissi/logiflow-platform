package com.logiflow.driver.infrastructure.persistence.mission;

import com.logiflow.driver.domain.model.activity.CurrentWork;
import com.logiflow.driver.domain.model.activity.CurrentWork.Activity;
import com.logiflow.driver.domain.model.activity.CurrentWork.ActivityStatus;
import com.logiflow.driver.domain.model.activity.CurrentWork.Load;
import com.logiflow.driver.domain.repository.route.CurrentWorkStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Two statements for a whole page of drivers.
@Repository
public class JdbcCurrentWorkStore implements CurrentWorkStore {

    // A BUSY driver has left for a stop: the route is the one that findCurrent returns.
    // It also stays open without any stop, while a failed mission waits for its outcome.
    // An OFFLINE driver has a route only after a breakdown, with parcels still on board.
    private static final String SELECT_ACTIVITIES = """
            SELECT c.*, n.ESTIMATED_ARRIVAL_AT
            FROM (
                SELECT p.*, ROW_NUMBER() OVER (
                    PARTITION BY p.DRIVER_ID ORDER BY p.ROUTE_DATE, p.ROUTE_REFERENCE) AS ROUTE_ORDER
                FROM (
                    SELECT
                        r.DRIVER_ID, r.ROUTE_ID, r.ROUTE_REFERENCE, r.ROUTE_DATE, d.AVAILABILITY,
                        COUNT(s.STOP_RANK) AS TOTAL_STOPS,
                        COUNT(s.COMPLETED_AT) AS COMPLETED_STOPS,
                        MIN(CASE WHEN s.COMPLETED_AT IS NULL THEN s.STOP_RANK END) AS NEXT_RANK,
                        COUNT(CASE WHEN s.STOP_TYPE = 'PICKUP' AND s.COMPLETED_AT IS NOT NULL
                            AND m.STATUS IN ('ASSIGNED', 'ACKNOWLEDGED') THEN 1 END) AS PARCELS_ON_BOARD
                    FROM ROUTES r
                    JOIN DRIVERS d ON d.DRIVER_ID = r.DRIVER_ID
                    LEFT JOIN ROUTE_STOPS s ON s.ROUTE_REFERENCE = r.ROUTE_REFERENCE
                    LEFT JOIN MISSIONS m ON m.MISSION_ID = s.MISSION_ID
                    WHERE r.DRIVER_ID IN (%s)
                    GROUP BY r.DRIVER_ID, r.ROUTE_ID, r.ROUTE_REFERENCE, r.ROUTE_DATE, d.AVAILABILITY
                ) p
                WHERE (p.AVAILABILITY = 'BUSY' AND (
                        (p.TOTAL_STOPS > p.COMPLETED_STOPS
                            AND (p.ROUTE_DATE >= ? OR p.COMPLETED_STOPS > 0))
                        OR EXISTS (SELECT 1 FROM MISSIONS f
                            WHERE f.ROUTE_REFERENCE = p.ROUTE_REFERENCE
                              AND f.STATUS = 'ACKNOWLEDGED'
                              AND f.FAILED_ATTEMPTS > 0 AND f.NEXT_ATTEMPT_AT IS NULL)))
                   OR (p.AVAILABILITY = 'OFFLINE' AND p.PARCELS_ON_BOARD > 0
                        AND EXISTS (SELECT 1 FROM INCIDENTS i
                            WHERE i.ROUTE_ID = p.ROUTE_ID AND i.REASON = 'VEHICLE_BREAKDOWN'))
            ) c
            LEFT JOIN ROUTE_STOPS n
                ON n.ROUTE_REFERENCE = c.ROUTE_REFERENCE AND n.STOP_RANK = c.NEXT_RANK
            WHERE c.ROUTE_ORDER = 1
            """;

    // From the missions rather than the current route: a parcel that could not be
    // delivered stays on board although its drop-off has left the route.
    private static final String SELECT_LOADS = """
            SELECT
                m.DRIVER_ID,
                COUNT(*) AS PARCEL_COUNT,
                SUM(m.PARCEL_WEIGHT_KG) AS WEIGHT_KG,
                SUM(m.PARCEL_VOLUME_M3) AS VOLUME_M3
            FROM MISSIONS m
            JOIN ROUTE_STOPS s ON s.MISSION_ID = m.MISSION_ID
            WHERE m.DRIVER_ID IN (%s)
              AND m.STATUS IN ('ASSIGNED', 'ACKNOWLEDGED')
              AND s.STOP_TYPE = 'PICKUP'
              AND s.COMPLETED_AT IS NOT NULL
            GROUP BY m.DRIVER_ID
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcCurrentWorkStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Map<UUID, CurrentWork> find(List<UUID> driverIds, LocalDate today) {

        if (driverIds.isEmpty()) {
            return Map.of();
        }

        String parameters = String.join(", ", Collections.nCopies(driverIds.size(), "?"));
        List<Object> arguments = new ArrayList<>(driverIds.stream().map(UUID::toString).toList());

        Map<UUID, Load> loads = new HashMap<>();
        jdbcTemplate.query(SELECT_LOADS.formatted(parameters),
                row -> { loads.put(driverId(row), mapLoad(row)); },
                arguments.toArray());

        arguments.add(Date.valueOf(today));

        Map<UUID, Activity> activities = new HashMap<>();
        jdbcTemplate.query(SELECT_ACTIVITIES.formatted(parameters),
                row -> { activities.put(driverId(row), mapActivity(row)); },
                arguments.toArray());

        Map<UUID, CurrentWork> works = new HashMap<>();
        for (UUID id : driverIds) {
            works.put(id, new CurrentWork(
                    activities.get(id), loads.getOrDefault(id, Load.EMPTY)));
        }
        return works;
    }

    private static UUID driverId(ResultSet row) throws SQLException {
        return UUID.fromString(row.getString("DRIVER_ID"));
    }

    private static Load mapLoad(ResultSet row) throws SQLException {
        return new Load(row.getInt("PARCEL_COUNT"),
                row.getBigDecimal("WEIGHT_KG"), row.getBigDecimal("VOLUME_M3"));
    }

    private static Activity mapActivity(ResultSet row) throws SQLException {

        boolean interrupted = "OFFLINE".equals(row.getString("AVAILABILITY"));

        return new Activity(
                interrupted ? ActivityStatus.INTERRUPTED : ActivityStatus.IN_PROGRESS,
                row.getString("ROUTE_REFERENCE"),
                row.getInt("COMPLETED_STOPS"),
                row.getInt("TOTAL_STOPS"),
                interrupted ? null : JdbcMissionStore.instant(row, "ESTIMATED_ARRIVAL_AT"));
    }
}

package com.logiflow.tracking.infrastructure.persistence.route;

import com.logiflow.tracking.domain.model.eta.Place;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.infrastructure.persistence.TourStore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Changes require the lock of the route, in the transaction of the caller.
@Repository
public class RouteStore {

    private final JdbcTemplate jdbc;

    RouteStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record RouteStop(
            UUID deliveryId, Stop.Type type, BigDecimal latitude, BigDecimal longitude,
            Instant startAt, Instant endAt, Instant completedAt
    ) {
    }

    // Returns the version of the last event applied to this route.
    public int lock(UUID routeId) {
        try {
            jdbc.update("INSERT INTO TRACKED_ROUTES (ROUTE_ID) VALUES (?)", routeId.toString());
        } catch (DuplicateKeyException known) {
            // The row already exists.
        }
        return jdbc.queryForObject("SELECT LAST_VERSION FROM TRACKED_ROUTES WHERE ROUTE_ID = ? FOR UPDATE",
                Integer.class, routeId.toString());
    }

    public void replace(UUID routeId, int version, UUID driverId, LocalDate date, List<RouteStop> stops) {
        jdbc.update("UPDATE TRACKED_ROUTES SET LAST_VERSION = ?, DRIVER_ID = ?, ROUTE_DATE = ? WHERE ROUTE_ID = ?",
                version, driverId.toString(), Date.valueOf(date), routeId.toString());
        jdbc.update("DELETE FROM TRACKED_STOPS WHERE ROUTE_ID = ?", routeId.toString());
        List<Object[]> rows = new ArrayList<>();
        for (RouteStop stop : stops) {
            rows.add(new Object[]{routeId.toString(), rows.size() + 1, stop.deliveryId().toString(),
                    stop.type().name(), stop.latitude(), stop.longitude(), TourStore.utc(stop.startAt()),
                    TourStore.utc(stop.endAt()),
                    stop.completedAt() == null ? null : TourStore.utc(stop.completedAt())});
        }
        jdbc.batchUpdate("""
                INSERT INTO TRACKED_STOPS (ROUTE_ID, STOP_RANK, DELIVERY_ID, STOP_TYPE, LATITUDE, LONGITUDE,
                    START_AT, END_AT, COMPLETED_AT) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, rows);
    }

    // The remaining stops of the route in progress. The one the driver has left for comes first.
    public List<Stop> remaining(UUID driverId) {
        return jdbc.query("""
                SELECT s.DELIVERY_ID, s.STOP_TYPE, s.LATITUDE, s.LONGITUDE, s.START_AT, s.END_AT,
                    CASE WHEN d.HEADING = s.STOP_TYPE THEN d.DEPARTED_AT END AS DEPARTED_AT,
                    CASE WHEN d.HEADING = s.STOP_TYPE THEN d.REACHED_AT END AS REACHED_AT,
                    CASE WHEN d.STATUS = 'INTERRUPTED' THEN 1 ELSE 0 END AS INTERRUPTED
                FROM TRACKED_STOPS s LEFT JOIN TRACKED_DELIVERIES d ON d.DELIVERY_ID = s.DELIVERY_ID
                WHERE s.COMPLETED_AT IS NULL AND s.ROUTE_ID = (
                    SELECT r.ROUTE_ID FROM TRACKED_ROUTES r
                    JOIN TRACKED_STOPS a ON a.ROUTE_ID = r.ROUTE_ID
                    LEFT JOIN TRACKED_DELIVERIES f ON f.DELIVERY_ID = a.DELIVERY_ID
                        AND f.DRIVER_ID = r.DRIVER_ID AND f.STATUS = 'ACTIVE'
                    WHERE r.DRIVER_ID = ?
                    GROUP BY r.ROUTE_ID, r.ROUTE_DATE
                    HAVING COUNT(*) > COUNT(a.COMPLETED_AT) AND COUNT(a.COMPLETED_AT) + COUNT(f.DELIVERY_ID) > 0
                    ORDER BY r.ROUTE_DATE, r.ROUTE_ID FETCH FIRST 1 ROW ONLY)
                ORDER BY CASE WHEN d.HEADING = s.STOP_TYPE THEN 0 ELSE 1 END, s.STOP_RANK
                """, (row, index) -> new Stop(UUID.fromString(row.getString("DELIVERY_ID")),
                        Stop.Type.valueOf(row.getString("STOP_TYPE")),
                        new Place(row.getDouble("LATITUDE"), row.getDouble("LONGITUDE")),
                        TourStore.instant(row, "START_AT"), TourStore.instant(row, "END_AT"),
                        TourStore.instant(row, "DEPARTED_AT"), TourStore.instant(row, "REACHED_AT"),
                        row.getInt("INTERRUPTED") == 1), driverId.toString());
    }

    // The stops are places of the clients: they leave with the positions of the tour.
    public void deleteBefore(LocalDate date) {
        jdbc.update("""
                DELETE FROM TRACKED_ROUTES r WHERE r.ROUTE_DATE < ?
                  AND NOT EXISTS (SELECT 1 FROM TOURS t WHERE t.DRIVER_ID = r.DRIVER_ID AND t.ENDED_AT IS NULL)
                """, Date.valueOf(date));
    }
}

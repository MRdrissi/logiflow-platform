package com.logiflow.tracking.infrastructure.persistence;

import com.logiflow.tracking.domain.model.DeliveryTracking;
import com.logiflow.tracking.domain.model.DeliveryTracking.Status;
import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Stop;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

// Changes require the lock of the delivery, in the transaction of the caller.
@Repository
public class DeliveryTrackingStore {

    private final JdbcTemplate jdbc;

    DeliveryTrackingStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private record Tracked(Status status, String driver, Instant since, Instant interruptedAt) {
    }

    // Returns the version of the last event applied to this delivery.
    public int lock(UUID deliveryId) {
        try {
            jdbc.update("INSERT INTO TRACKED_DELIVERIES (DELIVERY_ID) VALUES (?)", deliveryId.toString());
        } catch (DuplicateKeyException known) {
            // The row already exists.
        }
        return jdbc.queryForObject(
                "SELECT LAST_VERSION FROM TRACKED_DELIVERIES WHERE DELIVERY_ID = ? FOR UPDATE",
                Integer.class, deliveryId.toString());
    }

    public void setClient(UUID deliveryId, String clientId) {
        jdbc.update("UPDATE TRACKED_DELIVERIES SET CLIENT_ID = ? WHERE DELIVERY_ID = ?",
                clientId, deliveryId.toString());
    }

    // The client follows a driver from the departure or the transfer, never before.
    public void activate(UUID deliveryId, int version, UUID driverId, Instant at) {
        jdbc.update("""
                UPDATE TRACKED_DELIVERIES SET
                    TRACKED_SINCE = CASE WHEN STATUS = 'ACTIVE' AND DRIVER_ID = ? THEN TRACKED_SINCE ELSE ? END,
                    STATUS = 'ACTIVE', DRIVER_ID = ?, INTERRUPTED_AT = NULL, LAST_VERSION = ?
                WHERE DELIVERY_ID = ?
                """, driverId.toString(), TourStore.utc(at), driverId.toString(), version,
                deliveryId.toString());
    }

    // The stop the driver has left for or has reached. Without a type, they do neither.
    public void head(UUID deliveryId, Stop.Type stop, Instant departedAt, Instant reachedAt) {
        jdbc.update("""
                UPDATE TRACKED_DELIVERIES SET HEADING = ?, DEPARTED_AT = ?, REACHED_AT = ? WHERE DELIVERY_ID = ?
                """, stop == null ? null : stop.name(),
                departedAt == null ? null : TourStore.utc(departedAt),
                reachedAt == null ? null : TourStore.utc(reachedAt), deliveryId.toString());
    }

    public void interrupt(UUID deliveryId, int version, Instant at) {
        jdbc.update("""
                UPDATE TRACKED_DELIVERIES SET STATUS = 'INTERRUPTED', INTERRUPTED_AT = ?, LAST_VERSION = ?,
                    HEADING = NULL, DEPARTED_AT = NULL, REACHED_AT = NULL
                WHERE DELIVERY_ID = ?
                """, TourStore.utc(at), version, deliveryId.toString());
    }

    // Before a departure and after the end, there is nobody to follow.
    public void release(UUID deliveryId, int version, Status status) {
        jdbc.update("""
                UPDATE TRACKED_DELIVERIES SET STATUS = ?, DRIVER_ID = NULL, TRACKED_SINCE = NULL,
                    INTERRUPTED_AT = NULL, HEADING = NULL, DEPARTED_AT = NULL, REACHED_AT = NULL,
                    LAST_VERSION = ?
                WHERE DELIVERY_ID = ?
                """, status.name(), version, deliveryId.toString());
    }

    // Without a client, the caller is an administrator.
    public Optional<DeliveryTracking> find(UUID deliveryId, String clientId) {
        return jdbc.query("""
                SELECT STATUS, DRIVER_ID, TRACKED_SINCE, INTERRUPTED_AT FROM TRACKED_DELIVERIES
                WHERE DELIVERY_ID = ? AND (? IS NULL OR CLIENT_ID = ?)
                """, (row, index) -> new Tracked(Status.valueOf(row.getString("STATUS")),
                        row.getString("DRIVER_ID"), TourStore.instant(row, "TRACKED_SINCE"),
                        TourStore.instant(row, "INTERRUPTED_AT")),
                deliveryId.toString(), clientId, clientId).stream().findFirst()
                .map(tracked -> new DeliveryTracking(deliveryId, tracked.status(), position(tracked)));
    }

    private Position position(Tracked tracked) {
        if (tracked.since() == null) {
            return null;
        }
        return jdbc.query("""
                SELECT p.MEASURED_AT, p.LATITUDE, p.LONGITUDE
                FROM POSITIONS p JOIN TOURS t ON t.TOUR_ID = p.TOUR_ID
                WHERE t.DRIVER_ID = ? AND p.MEASURED_AT >= ? AND (? IS NULL OR p.MEASURED_AT <= ?)
                ORDER BY p.MEASURED_AT DESC FETCH FIRST 1 ROW ONLY
                """, TourStore.POSITION, tracked.driver(), TourStore.local(tracked.since()),
                end(tracked), end(tracked)).stream().findFirst().orElse(null);
    }

    private static Object end(Tracked tracked) {
        return tracked.interruptedAt() == null ? null : TourStore.local(tracked.interruptedAt());
    }
}

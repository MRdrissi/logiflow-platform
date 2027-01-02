package com.logiflow.tracking.infrastructure.persistence;

import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.Tour;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.UUID;

// Changes require the lock of the driver, in the transaction of the caller.
@Repository
public class TourStore {

    static final RowMapper<Position> POSITION = (row, index) -> new Position(
            row.getObject("MEASURED_AT", LocalDateTime.class).toInstant(ZoneOffset.UTC),
            row.getBigDecimal("LATITUDE"), row.getBigDecimal("LONGITUDE"));

    private final JdbcTemplate jdbc;

    TourStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UUID> lockAccount(String accountId) {
        return jdbc.query("SELECT DRIVER_ID FROM TRACKED_DRIVERS WHERE ACCOUNT_ID = ? FOR UPDATE",
                (row, index) -> UUID.fromString(row.getString(1)), accountId).stream().findFirst();
    }

    public Optional<UUID> driver(String accountId) {
        return jdbc.query("SELECT DRIVER_ID FROM TRACKED_DRIVERS WHERE ACCOUNT_ID = ?",
                (row, index) -> UUID.fromString(row.getString(1)), accountId).stream().findFirst();
    }

    // Returns the version of the last event applied to this driver.
    public int lockDriver(UUID driverId) {
        try {
            jdbc.update("INSERT INTO TRACKED_DRIVERS (DRIVER_ID) VALUES (?)", driverId.toString());
        } catch (DuplicateKeyException known) {
            // The row already exists.
        }
        return jdbc.queryForObject(
                "SELECT LAST_VERSION FROM TRACKED_DRIVERS WHERE DRIVER_ID = ? FOR UPDATE",
                Integer.class, driverId.toString());
    }

    // An event without an account keeps the known one.
    public void update(UUID driverId, int version, String accountId) {
        jdbc.update("""
                UPDATE TRACKED_DRIVERS SET LAST_VERSION = ?, ACCOUNT_ID = NVL(?, ACCOUNT_ID)
                WHERE DRIVER_ID = ?
                """, version, accountId, driverId.toString());
    }

    // Latest first.
    public List<Tour> of(UUID driverId) {
        return jdbc.query("""
                SELECT TOUR_ID, STARTED_AT, INTERRUPTED_AT, ENDED_AT FROM TOURS
                WHERE DRIVER_ID = ? ORDER BY STARTED_AT DESC
                """, (row, index) -> new Tour(UUID.fromString(row.getString("TOUR_ID")),
                        instant(row, "STARTED_AT"), instant(row, "INTERRUPTED_AT"),
                        instant(row, "ENDED_AT")), driverId.toString());
    }

    // By driver.
    public Map<UUID, Tour> open() {
        Map<UUID, Tour> open = new LinkedHashMap<>();
        jdbc.query("""
                SELECT DRIVER_ID, TOUR_ID, STARTED_AT, INTERRUPTED_AT FROM TOURS
                WHERE ENDED_AT IS NULL ORDER BY STARTED_AT, TOUR_ID
                """, (RowCallbackHandler) row -> open.put(UUID.fromString(row.getString("DRIVER_ID")),
                        new Tour(UUID.fromString(row.getString("TOUR_ID")), instant(row, "STARTED_AT"),
                                instant(row, "INTERRUPTED_AT"), null)));
        return open;
    }

    public void start(UUID driverId, Instant at) {
        jdbc.update("INSERT INTO TOURS (TOUR_ID, DRIVER_ID, STARTED_AT) VALUES (?, ?, ?)",
                UUID.randomUUID().toString(), driverId.toString(), utc(at));
    }

    public void interrupt(UUID tourId, Instant at) {
        jdbc.update("UPDATE TOURS SET INTERRUPTED_AT = ? WHERE TOUR_ID = ? AND INTERRUPTED_AT IS NULL",
                utc(at), tourId.toString());
    }

    public void end(UUID tourId, Instant at) {
        jdbc.update("UPDATE TOURS SET ENDED_AT = ? WHERE TOUR_ID = ? AND ENDED_AT IS NULL",
                utc(at), tourId.toString());
    }

    // After a breakdown, the tour lasts until every delivery of the driver is closed or with
    // another driver.
    public void endHandedOver(Instant at) {
        jdbc.update("""
                UPDATE TOURS t SET t.ENDED_AT = ?
                WHERE t.INTERRUPTED_AT IS NOT NULL AND t.ENDED_AT IS NULL
                  AND NOT EXISTS (SELECT 1 FROM TRACKED_DELIVERIES d
                      WHERE d.DRIVER_ID = t.DRIVER_ID AND d.STATUS IN ('ACTIVE', 'INTERRUPTED'))
                """, utc(at));
    }

    public int deleteEndedBefore(Instant limit) {
        return jdbc.update("DELETE FROM TOURS WHERE ENDED_AT < ?", utc(limit));
    }

    public Optional<Position> lastPosition(UUID tourId) {
        return jdbc.query("""
                SELECT MEASURED_AT, LATITUDE, LONGITUDE FROM POSITIONS
                WHERE TOUR_ID = ? ORDER BY MEASURED_AT DESC FETCH FIRST 1 ROW ONLY
                """, POSITION, tourId.toString()).stream().findFirst();
    }

    // In measurement order, the last one being the current one.
    public List<Position> latestPositions(UUID tourId, int count) {
        List<Position> latest = new ArrayList<>(jdbc.query("""
                SELECT MEASURED_AT, LATITUDE, LONGITUDE FROM POSITIONS
                WHERE TOUR_ID = ? ORDER BY MEASURED_AT DESC FETCH FIRST ? ROWS ONLY
                """, POSITION, tourId.toString(), count));
        Collections.reverse(latest);
        return latest;
    }

    public List<Position> positions(UUID tourId) {
        return jdbc.query("""
                SELECT MEASURED_AT, LATITUDE, LONGITUDE FROM POSITIONS
                WHERE TOUR_ID = ? ORDER BY MEASURED_AT
                """, POSITION, tourId.toString());
    }

    // Returns the number of new positions. The first copy of a position is kept.
    public int add(UUID tourId, SortedMap<Instant, Position> positions) {
        Set<Instant> known = new HashSet<>(jdbc.query("""
                SELECT MEASURED_AT FROM POSITIONS WHERE TOUR_ID = ? AND MEASURED_AT BETWEEN ? AND ?
                """, (row, index) -> row.getObject(1, LocalDateTime.class).toInstant(ZoneOffset.UTC),
                tourId.toString(), local(positions.firstKey()), local(positions.lastKey())));
        List<Object[]> rows = positions.entrySet().stream()
                .filter(entry -> !known.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .map(position -> new Object[]{tourId.toString(), local(position.measuredAt()),
                        position.latitude(), position.longitude()})
                .toList();
        jdbc.batchUpdate("""
                INSERT INTO POSITIONS (TOUR_ID, MEASURED_AT, LATITUDE, LONGITUDE) VALUES (?, ?, ?, ?)
                """, rows);
        return rows.size();
    }

    // Version of the next published position of this tour.
    public int nextVersion(UUID tourId) {
        jdbc.update("UPDATE TOURS SET LAST_VERSION = LAST_VERSION + 1 WHERE TOUR_ID = ?", tourId.toString());
        return jdbc.queryForObject("SELECT LAST_VERSION FROM TOURS WHERE TOUR_ID = ?",
                Integer.class, tourId.toString());
    }

    static LocalDateTime local(Instant at) {
        return LocalDateTime.ofInstant(at, ZoneOffset.UTC);
    }

    public static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }

    public static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}

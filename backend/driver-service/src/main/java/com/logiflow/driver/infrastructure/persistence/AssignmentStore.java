package com.logiflow.driver.infrastructure.persistence;

import com.logiflow.driver.domain.model.mission.Mission.Stop;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Candidate;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Position;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Reservation;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class AssignmentStore {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final JdbcTemplate jdbc;
    private final DriverStore drivers;
    private final RouteStopWriter stops;

    public AssignmentStore(JdbcTemplate jdbc, DriverStore drivers, RouteStopWriter stops) {
        this.jdbc = jdbc;
        this.drivers = drivers;
        this.stops = stops;
    }

    public record Route(UUID id, String reference) {}

    public int lock(UUID delivery) {
        try {
            jdbc.update("INSERT INTO ASSIGNMENT_REQUESTS (DELIVERY_ID) VALUES (?)", delivery.toString());
        } catch (DuplicateKeyException existing) {
            // A concurrent first event must finish before this statement can fail.
        }
        return jdbc.queryForObject("""
                SELECT LAST_VERSION FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ? FOR UPDATE
                """, Integer.class, delivery.toString());
    }

    public void buffer(DeliveryEnvelope event) {
        try {
            jdbc.update("""
                    INSERT INTO ASSIGNMENT_INBOX (DELIVERY_ID, EVENT_VERSION, CONTENT)
                    VALUES (?, ?, JSON(?))
                    """, event.aggregate().id().toString(), event.aggregate().version(),
                    JSON.writeValueAsString(event));
        } catch (DuplicateKeyException duplicate) {
            // The delivery lock protects the first committed copy of this version.
            var first = buffered(event.aggregate().id(), event.aggregate().version()).orElseThrow();
            if (!first.type().equals(event.type()) || !first.payload().equals(event.payload())) {
                throw new IllegalStateException("Conflicting buffered delivery version");
            }
        }
    }

    public Optional<DeliveryEnvelope> buffered(UUID id, int version) {
        return jdbc.query("""
                SELECT JSON_SERIALIZE(CONTENT RETURNING CLOB) FROM ASSIGNMENT_INBOX
                WHERE DELIVERY_ID = ? AND EVENT_VERSION = ?
                """, (row, n) -> DeliveryEnvelope.parse(row.getString(1)),
                id.toString(), version).stream().findFirst();
    }

    public boolean hasFuture(UUID id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ASSIGNMENT_INBOX WHERE DELIVERY_ID = ?",
                Integer.class, id.toString()) > 0;
    }

    public void advance(UUID delivery, int version) {
        int updated = jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET LAST_VERSION = ?
                WHERE DELIVERY_ID = ? AND LAST_VERSION = ?
                """, version, delivery.toString(), version - 1);
        if (updated != 1) throw new IllegalStateException("Delivery version gap");
        jdbc.update("DELETE FROM ASSIGNMENT_INBOX WHERE DELIVERY_ID = ? AND EVENT_VERSION = ?",
                delivery.toString(), version);
    }

    public void remember(UUID id, UUID correlation, DeliveryJob job) {
        jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'PENDING', CORRELATION_ID = ?, JOB = JSON(?)
                WHERE DELIVERY_ID = ?
                """, correlation.toString(), JSON.writeValueAsString(job), id.toString());
    }

    public DeliveryJob job(UUID id) {
        return jdbc.queryForObject("""
                SELECT JSON_SERIALIZE(JOB RETURNING CLOB) FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?
                """, (rs, n) -> JSON.readValue(rs.getString(1), DeliveryJob.class), id.toString());
    }

    public void reserve(UUID id, UUID route) {
        int updated = jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'PROPOSED', PROPOSED_ROUTE_ID = ?
                WHERE DELIVERY_ID = ? AND STATE = 'PENDING'
                """, route.toString(), id.toString());
        if (updated != 1) throw new IllegalStateException("Proposal already issued");
    }

    // Lock in a stable order, like shift changes. After acquiring a lock, reload
    // both the driver and the reservations so a waiting selector sees new work.
    public List<Candidate> candidates(DeliveryJob job) {
        var ids = jdbc.query("""
                SELECT d.DRIVER_ID FROM DRIVERS d JOIN DEPOTS p ON p.CODE = d.DEPOT_CODE
                WHERE d.ACCOUNT_STATUS = 'ACTIVE' AND d.AVAILABILITY IN ('AVAILABLE', 'BUSY')
                  AND NLSSORT(TRIM(p.CITY), 'NLS_SORT=BINARY_AI') = NLSSORT(?, 'NLS_SORT=BINARY_AI')
                ORDER BY d.DRIVER_ID
                """, (row, n) -> UUID.fromString(row.getString(1)), job.pickup().address().city().strip());
        List<Candidate> choices = new ArrayList<>();
        for (UUID id : ids) {
            if (drivers.lock(id).isEmpty()) continue;
            var current = drivers.find(id).orElseThrow();
            choices.add(new Candidate(current, reservations(id, job)));
        }
        return choices;
    }

    private List<Reservation> reservations(UUID driver, DeliveryJob job) {
        Instant dayStart = job.routeDate().atStartOfDay(DeliveryJob.ROUTE_ZONE).toInstant();
        Instant dayEnd = job.destination().timeWindow().endAt().atZone(DeliveryJob.ROUTE_ZONE)
                .toLocalDate().plusDays(1).atStartOfDay(DeliveryJob.ROUTE_ZONE).toInstant();
        var list = new ArrayList<>(jdbc.query("""
                SELECT PICKUP_START_AT, DESTINATION_END_AT, PICKUP_LATITUDE, PICKUP_LONGITUDE,
                    DESTINATION_LATITUDE, DESTINATION_LONGITUDE FROM MISSIONS
                WHERE DRIVER_ID = ? AND REMOVED_AT IS NULL
                  AND PICKUP_START_AT < ? AND DESTINATION_END_AT > ?
                ORDER BY PICKUP_START_AT, MISSION_ID
                """, (rs, n) -> new Reservation(rs.getObject(1, OffsetDateTime.class).toInstant(),
                        rs.getObject(2, OffsetDateTime.class).toInstant(),
                        new Position(rs.getBigDecimal(3), rs.getBigDecimal(4)),
                        new Position(rs.getBigDecimal(5), rs.getBigDecimal(6))),
                driver.toString(), utc(dayEnd), utc(dayStart)));
        var pending = jdbc.query("""
                SELECT JSON_SERIALIZE(a.JOB RETURNING CLOB)
                FROM ASSIGNMENT_REQUESTS a JOIN ROUTES r ON r.ROUTE_ID = a.PROPOSED_ROUTE_ID
                WHERE r.DRIVER_ID = ? AND a.STATE = 'PROPOSED' ORDER BY a.DELIVERY_ID
                """, (rs, n) -> JSON.readValue(rs.getString(1), DeliveryJob.class), driver.toString());
        for (var p : pending) {
            if (p.pickup().timeWindow().startAt().isBefore(dayEnd)
                    && p.destination().timeWindow().endAt().isAfter(dayStart)) {
                list.add(new Reservation(p.pickup().timeWindow().startAt(), p.destination().timeWindow().endAt(),
                        position(p.pickup()), position(p.destination())));
            }
        }
        return list;
    }

    private static Position position(Stop stop) {
        return new Position(stop.address().latitude(), stop.address().longitude());
    }

    public Route route(UUID driver, LocalDate day, UUID expected) {
        var found = jdbc.query("""
                SELECT ROUTE_ID, ROUTE_REFERENCE FROM ROUTES WHERE DRIVER_ID = ? AND ROUTE_DATE = ?
                """, (rs, n) -> new Route(UUID.fromString(rs.getString(1)), rs.getString(2)),
                driver.toString(), Date.valueOf(day)).stream().findFirst();
        if (found.isPresent()) {
            if (expected != null && !found.get().id().equals(expected)) {
                throw new IllegalStateException("Inconsistent driver route");
            }
            return found.get();
        }
        Long number = jdbc.queryForObject("SELECT ROUTE_NUMBER.NEXTVAL FROM DUAL", Long.class);
        var route = new Route(expected == null ? UUID.randomUUID() : expected,
                String.format(Locale.ROOT, "RT-%03d", number));
        jdbc.update("""
                INSERT INTO ROUTES (ROUTE_ID, DRIVER_ID, ROUTE_DATE, ROUTE_REFERENCE, ROUTE_VERSION)
                VALUES (?, ?, ?, ?, 1)
                """, route.id().toString(), driver.toString(), Date.valueOf(day), route.reference());
        return route;
    }

    public void confirm(UUID delivery, UUID driver, UUID routeId, Instant assignedAt) {
        var job = job(delivery);
        drivers.lock(driver).orElseThrow();
        Route route = route(driver, job.routeDate(), routeId);
        var p = job.pickup();
        var a = p.address();
        var d = job.destination();
        var b = d.address();
        UUID mission = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO MISSIONS (
                    MISSION_ID, DRIVER_ID, DELIVERY_ID, DELIVERY_REFERENCE, STATUS,
                    ROUTE_REFERENCE, ROUTE_DATE,
                    PICKUP_STREET, PICKUP_CITY, PICKUP_POSTAL_CODE, PICKUP_COUNTRY_CODE,
                    PICKUP_LATITUDE, PICKUP_LONGITUDE, PICKUP_START_AT, PICKUP_END_AT,
                    DESTINATION_STREET, DESTINATION_CITY, DESTINATION_POSTAL_CODE, DESTINATION_COUNTRY_CODE,
                    DESTINATION_LATITUDE, DESTINATION_LONGITUDE, DESTINATION_START_AT, DESTINATION_END_AT,
                    PARCEL_CATEGORY, PARCEL_WEIGHT_KG, PARCEL_FRAGILE, PARCEL_VOLUME_M3, ASSIGNED_AT
                ) VALUES (
                    ?, ?, ?, ?, 'ASSIGNED', ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?
                )
                """, mission.toString(), driver.toString(), delivery.toString(), job.reference(),
                route.reference(), Date.valueOf(job.routeDate()),
                a.street(), a.city(), a.postalCode(), a.countryCode(), a.latitude(), a.longitude(),
                utc(p.timeWindow().startAt()), utc(p.timeWindow().endAt()),
                b.street(), b.city(), b.postalCode(), b.countryCode(), b.latitude(), b.longitude(),
                utc(d.timeWindow().startAt()), utc(d.timeWindow().endAt()),
                job.parcel().category(), job.parcel().weightKg(), job.parcel().fragile() ? 1 : 0,
                job.parcel().volumeM3(), utc(assignedAt));
        stops.add(route.reference(), mission);
        jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'ASSIGNED', PROPOSED_ROUTE_ID = NULL
                WHERE DELIVERY_ID = ?
                """, delivery.toString());
    }

    public void reassign(UUID delivery, UUID previousDriver, UUID previousRoute, Instant at) {
        var current = currentMission(delivery)
                .filter(m -> m.driver().equals(previousDriver) && m.route().equals(previousRoute))
                .orElseThrow(() -> new IllegalStateException("Previous mission does not match"));
        withdraw(current, "REASSIGNED", at);
    }

    public void cancel(UUID delivery, Instant at) {
        currentMission(delivery).ifPresent(current -> withdraw(current, "CANCELLED", at));
        jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'CANCELLED', PROPOSED_ROUTE_ID = NULL, JOB = NULL
                WHERE DELIVERY_ID = ?
                """, delivery.toString());
    }

    private record CurrentMission(UUID id, UUID driver, UUID route, String reference) {}

    private Optional<CurrentMission> currentMission(UUID delivery) {
        return jdbc.query("""
                SELECT m.MISSION_ID, m.DRIVER_ID, r.ROUTE_ID, r.ROUTE_REFERENCE
                FROM MISSIONS m JOIN ROUTES r ON r.ROUTE_REFERENCE = m.ROUTE_REFERENCE
                WHERE m.DELIVERY_ID = ? AND m.REMOVED_AT IS NULL
                """, (rs, n) -> new CurrentMission(UUID.fromString(rs.getString(1)),
                        UUID.fromString(rs.getString(2)), UUID.fromString(rs.getString(3)), rs.getString(4)),
                delivery.toString()).stream().findFirst();
    }

    // The row stays for the driver, only its stops leave the route.
    private void withdraw(CurrentMission mission, String status, Instant at) {
        jdbc.update("UPDATE MISSIONS SET STATUS = ?, REMOVED_AT = ? WHERE MISSION_ID = ?",
                status, utc(at), mission.id().toString());
        stops.remove(mission.reference(), mission.id());
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}

package com.logiflow.driver.infrastructure.persistence;

import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.Mission.Address;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// What a breakdown leaves to other drivers. The caller holds the lock of the delivery.
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class BreakdownStore {

    // The latest one: a driver may break down twice on the same route.
    private static final String LATEST = """
            SELECT i.INCIDENT_ID, i.INCIDENT_REFERENCE, i.LATITUDE, i.LONGITUDE
            FROM INCIDENTS i
            WHERE i.ROUTE_ID = ? AND i.REASON = 'VEHICLE_BREAKDOWN'
            ORDER BY i.REPORTED_AT DESC, i.INCIDENT_ID
            FETCH FIRST 1 ROW ONLY
            """;

    // Missions that an unavailable driver can no longer start, and transfers this driver
    // can no longer receive. A parcel on board waits for the interruption instead.
    private static final String ABANDONED = """
            SELECT m.DELIVERY_ID
            FROM MISSIONS m
            JOIN ROUTES r ON r.ROUTE_REFERENCE = m.ROUTE_REFERENCE
            JOIN DRIVERS d ON d.DRIVER_ID = m.DRIVER_ID
            JOIN ASSIGNMENT_REQUESTS a ON a.DELIVERY_ID = m.DELIVERY_ID
            WHERE m.STATUS IN ('ASSIGNED', 'ACKNOWLEDGED', 'INCOMING')
              AND a.STATE = 'ASSIGNED'
              AND (m.FAILED_ATTEMPTS = 0 OR m.NEXT_ATTEMPT_AT IS NOT NULL)
              AND d.AVAILABILITY = 'OFFLINE'
              AND EXISTS (SELECT 1 FROM INCIDENTS i
                  WHERE i.ROUTE_ID = r.ROUTE_ID AND i.REASON = 'VEHICLE_BREAKDOWN')
              AND NOT EXISTS (SELECT 1 FROM ROUTE_STOPS s
                  WHERE s.MISSION_ID = m.MISSION_ID AND s.STOP_TYPE = 'PICKUP'
                    AND s.COMPLETED_AT IS NOT NULL)
            """;

    private final JdbcTemplate jdbc;

    BreakdownStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Breakdown(UUID incident, String reference, BigDecimal latitude, BigDecimal longitude) {}

    public Optional<Breakdown> latest(UUID route) {
        return jdbc.query(LATEST, (rs, n) -> new Breakdown(UUID.fromString(rs.getString(1)),
                rs.getString(2), rs.getBigDecimal(3), rs.getBigDecimal(4)),
                route.toString()).stream().findFirst();
    }

    public List<UUID> abandoned() {
        return jdbc.query(ABANDONED + " ORDER BY m.PICKUP_END_AT, m.DELIVERY_ID",
                (rs, n) -> UUID.fromString(rs.getString(1)));
    }

    public boolean isAbandoned(UUID delivery) {
        return !jdbc.queryForList(ABANDONED + " AND m.DELIVERY_ID = ?", String.class,
                delivery.toString()).isEmpty();
    }

    // Where the driver waits: the last recorded position, or the last executed stop, which
    // exists because the parcel was collected.
    public Address meetingPoint(Breakdown breakdown, String route, Address pickup) {
        if (breakdown.latitude() != null) {
            return new Address("Meeting point " + breakdown.reference(), pickup.city(), null,
                    pickup.countryCode(), breakdown.latitude(), breakdown.longitude());
        }
        // The stops of a parcel already received have left the route: the place is the same.
        var known = jdbc.query("""
                SELECT m.PICKUP_STREET, m.PICKUP_LATITUDE, m.PICKUP_LONGITUDE
                FROM TRANSFERS t JOIN MISSIONS m ON m.MISSION_ID = t.TO_MISSION_ID
                WHERE t.INCIDENT_ID = ? AND t.RECEIVED_AT IS NOT NULL
                FETCH FIRST 1 ROW ONLY
                """, (rs, n) -> new Address(rs.getString(1), pickup.city(), null, pickup.countryCode(),
                        rs.getBigDecimal(2), rs.getBigDecimal(3)), breakdown.incident().toString());
        if (!known.isEmpty()) return known.get(0);
        return jdbc.queryForObject("""
                SELECT CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_STREET WHEN 'RETURN' THEN m.RETURN_STREET
                        ELSE m.DESTINATION_STREET END,
                    CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_LATITUDE WHEN 'RETURN' THEN m.RETURN_LATITUDE
                        ELSE m.DESTINATION_LATITUDE END,
                    CASE s.STOP_TYPE WHEN 'PICKUP' THEN m.PICKUP_LONGITUDE WHEN 'RETURN' THEN m.RETURN_LONGITUDE
                        ELSE m.DESTINATION_LONGITUDE END
                FROM ROUTE_STOPS s JOIN MISSIONS m ON m.MISSION_ID = s.MISSION_ID
                WHERE s.ROUTE_REFERENCE = ? AND s.COMPLETED_AT IS NOT NULL
                ORDER BY s.STOP_RANK DESC
                FETCH FIRST 1 ROW ONLY
                """, (rs, n) -> new Address(rs.getString(1), pickup.city(), null, pickup.countryCode(),
                        rs.getBigDecimal(2), rs.getBigDecimal(3)), route);
    }

    // Opened once, even if the breakdown is reported again.
    void openTransfer(Breakdown breakdown, UUID mission, UUID delivery, Instant at) {
        int opened = jdbc.update("""
                INSERT INTO TRANSFERS (TRANSFER_ID, INCIDENT_ID, FROM_MISSION_ID, OPENED_AT)
                SELECT ?, ?, ?, ? FROM DUAL
                WHERE NOT EXISTS (SELECT 1 FROM TRANSFERS WHERE FROM_MISSION_ID = ?)
                """, UUID.randomUUID().toString(), breakdown.incident().toString(), mission.toString(),
                utc(at), mission.toString());
        if (opened == 1) {
            addStep(breakdown.incident(), IncidentStepType.TRANSFER_OPENED, delivery, null, at);
        }
    }

    boolean hasTransfer(UUID from) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM TRANSFERS WHERE FROM_MISSION_ID = ?",
                Integer.class, from.toString()) > 0;
    }

    void assignTransfer(UUID from, UUID to, UUID delivery, UUID driver, Instant at) {
        int updated = jdbc.update("""
                UPDATE TRANSFERS SET TO_MISSION_ID = ? WHERE FROM_MISSION_ID = ? AND TO_MISSION_ID IS NULL
                """, to.toString(), from.toString());
        if (updated != 1) throw new IllegalStateException("The transfer already has a driver");
        addStep(incident(from), IncidentStepType.TRANSFER_ASSIGNED, delivery, driver, at);
    }

    // The handover was confirmed for this receiver only.
    void releaseTransfer(UUID to) {
        jdbc.update("""
                UPDATE TRANSFERS SET TO_MISSION_ID = NULL, HANDED_OVER_AT = NULL WHERE TO_MISSION_ID = ?
                """, to.toString());
    }

    void confirmHandover(UUID from, UUID delivery, UUID driver, Instant at) {
        confirm("""
                UPDATE TRANSFERS SET HANDED_OVER_AT = ?
                WHERE FROM_MISSION_ID = ? AND TO_MISSION_ID IS NOT NULL AND HANDED_OVER_AT IS NULL
                """, IncidentStepType.HANDOVER_CONFIRMED, from, delivery, driver, at);
    }

    void confirmReceipt(UUID from, UUID delivery, UUID driver, Instant at) {
        confirm("""
                UPDATE TRANSFERS SET RECEIVED_AT = ?
                WHERE FROM_MISSION_ID = ? AND HANDED_OVER_AT IS NOT NULL AND RECEIVED_AT IS NULL
                """, IncidentStepType.RECEIPT_CONFIRMED, from, delivery, driver, at);
    }

    void resumeTransfer(UUID to, Instant at) {
        int updated = jdbc.update("""
                UPDATE TRANSFERS SET RESUMED_AT = ?
                WHERE TO_MISSION_ID = ? AND RECEIVED_AT IS NOT NULL AND RESUMED_AT IS NULL
                """, utc(at), to.toString());
        if (updated != 1) throw new IllegalStateException("The transfer is not waiting for the resumption");
    }

    private void confirm(
            String update, IncidentStepType step, UUID from, UUID delivery, UUID driver, Instant at
    ) {
        if (jdbc.update(update, utc(at), from.toString()) != 1) {
            throw new IllegalStateException("The transfer is not waiting for this confirmation");
        }
        addStep(incident(from), step, delivery, driver, at);
    }

    private UUID incident(UUID from) {
        return UUID.fromString(jdbc.queryForObject(
                "SELECT INCIDENT_ID FROM TRANSFERS WHERE FROM_MISSION_ID = ?", String.class, from.toString()));
    }

    // The next attempt is null when none is planned.
    void addAttempt(UUID delivery, int attempt, Instant next, Instant at) {
        lastFailure(delivery, false).ifPresent(incident -> addStep(incident,
                next == null ? IncidentStepType.ATTEMPTS_EXHAUSTED : IncidentStepType.ATTEMPT_RESCHEDULED,
                delivery, null, attempt, next, at));
    }

    // The consequence of the last failure, even if another driver reported it. A closure always
    // follows another decision: a later report without any decision is not its cause.
    void addOutcome(UUID delivery, IncidentStepType type, Instant at) {
        lastFailure(delivery, type == IncidentStepType.DELIVERY_FAILED)
                .ifPresent(incident -> addStep(incident, type, delivery, null, at));
    }

    private Optional<UUID> lastFailure(UUID delivery, boolean decided) {
        return jdbc.query("""
                SELECT i.INCIDENT_ID FROM INCIDENTS i
                JOIN INCIDENT_OPERATIONS o ON o.INCIDENT_ID = i.INCIDENT_ID
                JOIN MISSIONS m ON m.MISSION_ID = o.MISSION_ID
                WHERE m.DELIVERY_ID = ? AND i.REASON IN ('SENDER_UNAVAILABLE', 'RECIPIENT_UNAVAILABLE',
                    'PARCEL_REFUSED', 'PARCEL_NOT_COMPLIANT', 'HANDOVER_FAILED')
                  AND (? = 0 OR EXISTS (SELECT 1 FROM INCIDENT_STEPS s
                      WHERE s.INCIDENT_ID = i.INCIDENT_ID AND s.DELIVERY_ID = m.DELIVERY_ID))
                ORDER BY i.REPORTED_AT DESC, i.INCIDENT_ID
                FETCH FIRST 1 ROW ONLY
                """, (rs, n) -> UUID.fromString(rs.getString(1)), delivery.toString(), decided ? 1 : 0)
                .stream().findFirst();
    }

    void addStep(UUID incident, IncidentStepType type, UUID delivery, UUID driver, Instant at) {
        addStep(incident, type, delivery, driver, null, null, at);
    }

    // Deliveries of the same incident are handled in parallel: the incident gives the rank.
    private void addStep(
            UUID incident, IncidentStepType type, UUID delivery, UUID driver,
            Integer attempt, Instant next, Instant at
    ) {
        jdbc.queryForObject("SELECT INCIDENT_ID FROM INCIDENTS WHERE INCIDENT_ID = ? FOR UPDATE",
                String.class, incident.toString());
        jdbc.update("""
                INSERT INTO INCIDENT_STEPS (INCIDENT_ID, STEP_RANK, STEP_TYPE, OCCURRED_AT,
                    DELIVERY_ID, DRIVER_ID, ATTEMPT, NEXT_ATTEMPT_AT)
                SELECT ?, MAX(STEP_RANK) + 1, ?, ?, ?, ?, ?, ? FROM INCIDENT_STEPS WHERE INCIDENT_ID = ?
                """, incident.toString(), type.name(), utc(at), delivery.toString(),
                driver == null ? null : driver.toString(), attempt,
                next == null ? null : utc(next), incident.toString());
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}

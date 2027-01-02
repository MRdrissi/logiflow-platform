package com.logiflow.driver.infrastructure.persistence.incident;

import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.repository.incident.IncidentFilter;
import com.logiflow.driver.domain.repository.incident.IncidentStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class JdbcIncidentStore implements IncidentStore {

    private static final String INSERT = """
            INSERT INTO INCIDENTS (
                INCIDENT_ID, INCIDENT_REFERENCE, DRIVER_ID, ROUTE_ID, INCIDENT_SCOPE, REASON,
                DESCRIPTION, LATITUDE, LONGITUDE, REPORTED_AT
            )
            SELECT ?, ?, DRIVER_ID, ROUTE_ID, ?, ?, ?, ?, ?, ?
            FROM ROUTES
            WHERE DRIVER_ID = ? AND ROUTE_REFERENCE = ?
            """;

    private static final String INSERT_OPERATION = """
            INSERT INTO INCIDENT_OPERATIONS (INCIDENT_ID, MISSION_ID, PARCEL_ON_BOARD)
            SELECT ?, MISSION_ID, ?
            FROM MISSIONS
            WHERE DRIVER_ID = ? AND ROUTE_REFERENCE = ? AND DELIVERY_ID = ?
              AND STATUS IN ('ASSIGNED', 'ACKNOWLEDGED', 'INCOMING')
            """;

    // %s selects the identifiers of the incidents to read.
    private static final String SELECT = """
            SELECT i.*, r.ROUTE_REFERENCE, d.FIRST_NAME, d.LAST_NAME
            FROM INCIDENTS i
            JOIN ROUTES r ON r.ROUTE_ID = i.ROUTE_ID
            JOIN DRIVERS d ON d.DRIVER_ID = i.DRIVER_ID
            WHERE i.INCIDENT_ID IN (%s)
            ORDER BY i.REPORTED_AT DESC, i.INCIDENT_ID
            """;

    private static final String SELECT_OPERATIONS = """
            SELECT o.INCIDENT_ID, m.DELIVERY_ID, m.DELIVERY_REFERENCE, o.PARCEL_ON_BOARD
            FROM INCIDENT_OPERATIONS o
            JOIN MISSIONS m ON m.MISSION_ID = o.MISSION_ID
            WHERE o.INCIDENT_ID IN (%s)
            ORDER BY m.DELIVERY_REFERENCE
            """;

    private static final String SELECT_STEPS = """
            SELECT s.INCIDENT_ID, s.STEP_TYPE, s.OCCURRED_AT, s.DELIVERY_ID,
                s.DRIVER_ID, d.FIRST_NAME, d.LAST_NAME, s.ATTEMPT, s.NEXT_ATTEMPT_AT
            FROM INCIDENT_STEPS s
            LEFT JOIN DRIVERS d ON d.DRIVER_ID = s.DRIVER_ID
            WHERE s.INCIDENT_ID IN (%s)
            ORDER BY s.STEP_RANK
            """;

    private static final String PARCELS_TO_TRANSFER = """
            SELECT COUNT(*)
            FROM MISSIONS m
            JOIN ROUTES r ON r.ROUTE_REFERENCE = m.ROUTE_REFERENCE
            JOIN ROUTE_STOPS s ON s.MISSION_ID = m.MISSION_ID AND s.STOP_TYPE = 'PICKUP'
            WHERE m.DRIVER_ID = ?
              AND m.STATUS IN ('ASSIGNED', 'ACKNOWLEDGED')
              AND s.COMPLETED_AT IS NOT NULL
              AND EXISTS (SELECT 1 FROM INCIDENTS i
                  WHERE i.ROUTE_ID = r.ROUTE_ID AND i.REASON = 'VEHICLE_BREAKDOWN')
            """;

    private static final String FILTER = """
            FROM INCIDENTS f
            WHERE (? IS NULL OR f.DRIVER_ID = ?)
              AND (? IS NULL OR EXISTS (
                  SELECT 1 FROM INCIDENT_OPERATIONS fo
                  JOIN MISSIONS fm ON fm.MISSION_ID = fo.MISSION_ID
                  WHERE fo.INCIDENT_ID = f.INCIDENT_ID AND fm.DELIVERY_ID = ?))
            """;

    private static final String SELECT_PAGE = "SELECT f.INCIDENT_ID " + FILTER + """
            ORDER BY f.REPORTED_AT DESC, f.INCIDENT_ID
            OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcIncidentStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<Incident> find(UUID incidentId) {
        return read("?", incidentId.toString()).stream().findFirst();
    }

    @Override
    public List<Incident> search(IncidentFilter filter) {
        String driver = text(filter.driverId());
        String delivery = text(filter.deliveryId());

        return read(SELECT_PAGE, driver, driver, delivery, delivery,
                filter.offset(), filter.size());
    }

    @Override
    public long count(IncidentFilter filter) {
        String driver = text(filter.driverId());
        String delivery = text(filter.deliveryId());

        return jdbcTemplate.queryForObject("SELECT COUNT(*) " + FILTER, Long.class,
                driver, driver, delivery, delivery);
    }

    @Override
    public boolean holdsParcelsToTransfer(UUID driverId) {
        return jdbcTemplate.queryForObject(PARCELS_TO_TRANSFER, Integer.class,
                driverId.toString()) > 0;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Incident insert(
            ReportIncident command, UUID driverId, String routeReference,
            Set<UUID> deliveries, Set<UUID> onBoard, Instant reportedAt
    ) {
        String id = command.incidentId().toString();
        OffsetDateTime at = reportedAt.atOffset(ZoneOffset.UTC);
        Long number = jdbcTemplate.queryForObject(
                "SELECT INCIDENT_NUMBER.NEXTVAL FROM DUAL", Long.class);
        // A breakdown happens at the last recorded position: the driver sends nothing.
        Incident.Position position = command.reason() == IncidentReason.VEHICLE_BREAKDOWN
                ? lastPosition(driverId) : null;
        BigDecimal latitude = position == null ? null : position.latitude();
        BigDecimal longitude = position == null ? null : position.longitude();

        requireOne(jdbcTemplate.update(INSERT,
                id, String.format(Locale.ROOT, "INC-%03d", number),
                command.scope().name(), command.reason().name(), command.description(),
                latitude, longitude, at, driverId.toString(), routeReference));

        for (UUID delivery : deliveries) {
            requireOne(jdbcTemplate.update(INSERT_OPERATION,
                    id, onBoard.contains(delivery) ? 1 : 0,
                    driverId.toString(), routeReference, delivery.toString()));
        }

        jdbcTemplate.update("""
                INSERT INTO INCIDENT_STEPS (INCIDENT_ID, STEP_RANK, STEP_TYPE, OCCURRED_AT)
                VALUES (?, 1, ?, ?)
                """, id, IncidentStepType.REPORTED.name(), at);

        return find(command.incidentId()).orElseThrow();
    }

    // A position of an earlier shift says nothing about this one.
    private Incident.Position lastPosition(UUID driverId) {
        return jdbcTemplate.query("""
                SELECT p.LATITUDE, p.LONGITUDE
                FROM DRIVER_POSITIONS p JOIN DRIVERS d ON d.DRIVER_ID = p.DRIVER_ID
                WHERE p.DRIVER_ID = ? AND p.MEASURED_AT >= d.SHIFT_STARTED_AT
                """, (row, index) -> new Incident.Position(
                        row.getBigDecimal("LATITUDE"), row.getBigDecimal("LONGITUDE")),
                driverId.toString()).stream().findFirst().orElse(null);
    }

    private static void requireOne(int rows) {
        if (rows != 1) {
            throw new IllegalStateException("The incident does not match the current route");
        }
    }

    private List<Incident> read(String identifiers, Object... arguments) {

        Map<String, List<Incident.Operation>> operations = new HashMap<>();
        jdbcTemplate.query(SELECT_OPERATIONS.formatted(identifiers), row -> {
            operations.computeIfAbsent(row.getString("INCIDENT_ID"), id -> new ArrayList<>())
                    .add(new Incident.Operation(
                            UUID.fromString(row.getString("DELIVERY_ID")),
                            row.getString("DELIVERY_REFERENCE"),
                            row.getBoolean("PARCEL_ON_BOARD")));
        }, arguments);

        Map<String, List<Incident.Step>> steps = new HashMap<>();
        jdbcTemplate.query(SELECT_STEPS.formatted(identifiers), row -> {
            steps.computeIfAbsent(row.getString("INCIDENT_ID"), id -> new ArrayList<>())
                    .add(new Incident.Step(
                            IncidentStepType.valueOf(row.getString("STEP_TYPE")),
                            instant(row, "OCCURRED_AT"),
                            id(row.getString("DELIVERY_ID")),
                            row.getString("DRIVER_ID") == null ? null
                                    : new Incident.StepDriver(id(row.getString("DRIVER_ID")),
                                            row.getString("FIRST_NAME"), row.getString("LAST_NAME")),
                            row.getObject("ATTEMPT") == null ? null : row.getInt("ATTEMPT"),
                            optionalInstant(row, "NEXT_ATTEMPT_AT")));
        }, arguments);

        return jdbcTemplate.query(SELECT.formatted(identifiers), (row, index) -> {
            String id = row.getString("INCIDENT_ID");
            return map(row, operations.getOrDefault(id, List.of()),
                    steps.getOrDefault(id, List.of()));
        }, arguments);
    }

    private static Incident map(
            ResultSet row, List<Incident.Operation> operations, List<Incident.Step> steps
    ) throws SQLException {

        BigDecimal latitude = row.getBigDecimal("LATITUDE");

        return new Incident(
                UUID.fromString(row.getString("INCIDENT_ID")),
                row.getString("INCIDENT_REFERENCE"),
                IncidentScope.valueOf(row.getString("INCIDENT_SCOPE")),
                IncidentReason.valueOf(row.getString("REASON")),
                row.getString("DESCRIPTION"),
                new Incident.Reporter(UUID.fromString(row.getString("DRIVER_ID")),
                        row.getString("FIRST_NAME"), row.getString("LAST_NAME")),
                new Incident.Route(UUID.fromString(row.getString("ROUTE_ID")),
                        row.getString("ROUTE_REFERENCE")),
                latitude == null ? null
                        : new Incident.Position(latitude, row.getBigDecimal("LONGITUDE")),
                instant(row, "REPORTED_AT"),
                List.copyOf(operations),
                List.copyOf(steps));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static Instant optionalInstant(ResultSet row, String column) throws SQLException {
        return row.getObject(column) == null ? null : instant(row, column);
    }

    private static UUID id(String value) {
        return value == null ? null : UUID.fromString(value);
    }

    private static String text(UUID value) {
        return value == null ? null : value.toString();
    }
}

package com.logiflow.delivery.application.query;

import com.logiflow.delivery.domain.event.DeliveryAssigned;
import com.logiflow.delivery.domain.event.DeliveryAttemptFailed;
import com.logiflow.delivery.domain.event.DeliveryCancelled;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.event.DeliveryDropOffReached;
import com.logiflow.delivery.domain.event.DeliveryDropOffStarted;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryInterrupted;
import com.logiflow.delivery.domain.event.DeliveryPickupReached;
import com.logiflow.delivery.domain.event.DeliveryPickupStarted;
import com.logiflow.delivery.domain.event.DeliveryReassigned;
import com.logiflow.delivery.domain.event.DeliveryRecipientVerified;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.event.DeliveryReturnReached;
import com.logiflow.delivery.domain.event.DeliveryReturnRequired;
import com.logiflow.delivery.domain.event.DeliveryReturnStarted;
import com.logiflow.delivery.domain.event.DeliveryReturned;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.repository.DriverContactStore;
import com.logiflow.delivery.dto.AssignedDriver;
import com.logiflow.delivery.dto.DeliveryView;

import com.fasterxml.jackson.annotation.JsonInclude;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
public class DeliveryQueries {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    // DRIVER_ID is null in every state where nobody may contact the driver.
    private static final String COLUMNS =
            "SELECT d.*, c.FIRST_NAME, c.LAST_NAME, c.PHONE_NUMBER, c.VEHICLE_BRAND, c.VEHICLE_MODEL";
    private static final String TABLES = """
             FROM DELIVERY_READ_MODEL d
            LEFT JOIN DRIVER_CONTACTS c ON c.DRIVER_ID = d.DRIVER_ID
            """;

    private final JdbcTemplate jdbc;
    private final DriverContactStore drivers;

    public DeliveryQueries(JdbcTemplate jdbc, DriverContactStore drivers) {
        this.jdbc = jdbc;
        this.drivers = drivers;
    }

    public record Reader(String subject, boolean admin) {
        public Reader {
            if (subject == null || subject.isBlank()) {
                throw new IllegalArgumentException("Missing subject");
            }
        }
    }
    public record Page(List<DeliveryView> content, int page, int size,
                       long totalElements, long totalPages) {}
    // The operation and the attempt are present only for a failed one.
    // The expected arrival and the delay in minutes, 0 when on time, come with a resumption.
    public record Step(String type, DeliveryStatus status, int version, Instant occurredAt,
                       @JsonInclude(JsonInclude.Include.NON_NULL) DeliveryOperation operation,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Integer attempt,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Instant estimatedArrivalAt,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Integer delayMinutes) {}
    public record History(UUID deliveryId, List<Step> events) {}

    public DeliveryView detail(Reader reader, UUID id) {
        String sql = COLUMNS + TABLES + " WHERE d.DELIVERY_ID = ?";
        Object[] args = {id.toString()};
        if (!reader.admin()) {
            sql += " AND d.CLIENT_ID = ?";
            args = new Object[]{id.toString(), reader.subject()};
        }
        return jdbc.query(sql, (row, index) -> mapWithDriver(row, index, reader.admin()), args)
                .stream().findFirst()
                .orElseThrow(() -> new DeliveryNotFoundException(id));
    }

    public History history(Reader reader, UUID id) {
        String condition = "";
        Object[] args = {id.toString()};
        if (!reader.admin()) {
            condition = " AND d.CLIENT_ID = ?";
            args = new Object[]{id.toString(), reader.subject()};
        }
        return history(id, null, condition, args);
    }

    // Only the steps made while this driver was in charge, even once the delivery is closed.
    // A delivery of another driver stays unknown to the caller.
    public History driverHistory(String accountId, UUID id) {
        UUID driver = drivers.findDriverId(accountId)
                .orElseThrow(() -> new DeliveryNotFoundException(id));
        return history(id, driver.toString(), "", id.toString());
    }

    private History history(UUID id, String onlyDriver, String condition, Object... args) {
        // One read-model query enforces ownership and reads a consistent timeline.
        String sql = """
                SELECT t.EVENT_TYPE, t.DRIVER_ID, t.AGGREGATE_VERSION, t.OCCURRED_AT, t.ESTIMATED_ARRIVAL_AT,
                    d.DESTINATION_JSON
                FROM DELIVERY_TIMELINE t
                JOIN DELIVERY_READ_MODEL d ON d.DELIVERY_ID = t.DELIVERY_ID
                WHERE d.DELIVERY_ID = ?
                """;
        // The status and the attempts depend on the earlier steps, whoever made them.
        List<Step> steps = new ArrayList<>();
        List<Step> visible = new ArrayList<>();
        jdbc.query(sql + condition + " ORDER BY t.AGGREGATE_VERSION", (row, index) -> {
            String type = row.getString("EVENT_TYPE");
            DeliveryStatus status = switch (type) {
                case DeliveryCreated.TYPE -> DeliveryStatus.REQUESTED;
                case DeliveryAssigned.TYPE -> DeliveryStatus.SCHEDULED;
                case DeliveryPickupStarted.TYPE, DeliveryPickupReached.TYPE -> DeliveryStatus.PICKING_UP;
                case DeliveryCollected.TYPE, DeliveryDropOffStarted.TYPE, DeliveryDropOffReached.TYPE,
                     DeliveryRecipientVerified.TYPE, DeliveryReturnRequired.TYPE, DeliveryReturnStarted.TYPE,
                     DeliveryReturnReached.TYPE, DeliveryReturned.TYPE -> DeliveryStatus.IN_TRANSIT;
                // They keep the status of the step before them.
                case DeliveryReassigned.TYPE, DeliveryInterrupted.TYPE, DeliveryAttemptFailed.TYPE,
                     DeliveryResumed.TYPE ->
                         steps.get(steps.size() - 1).status();
                case DeliveryCompleted.TYPE -> DeliveryStatus.DELIVERED;
                case DeliveryFailed.TYPE -> DeliveryStatus.FAILED;
                case DeliveryCancelled.TYPE -> DeliveryStatus.CANCELLED;
                default -> throw new IllegalStateException("Unknown timeline event");
            };
            boolean returning = steps.stream().anyMatch(step -> DeliveryReturnRequired.TYPE.equals(step.type()));
            // The attempts of each operation are counted apart.
            DeliveryOperation operation = !DeliveryAttemptFailed.TYPE.equals(type) ? null
                    : status == DeliveryStatus.PICKING_UP ? DeliveryOperation.PICKUP
                    : returning ? DeliveryOperation.RETURN : DeliveryOperation.DROP_OFF;
            Integer attempt = operation == null ? null
                    : 1 + (int) steps.stream().filter(step -> step.operation() == operation).count();
            var estimated = row.getObject("ESTIMATED_ARRIVAL_AT", OffsetDateTime.class);
            Instant arrival = estimated == null ? null : estimated.toInstant();
            // The window agreed with the recipient does not concern a return.
            Integer delay = arrival == null ? null : returning ? Integer.valueOf(0) : JSON.readValue(
                    row.getString("DESTINATION_JSON"), DeliveryPoint.class).timeWindow().minutesLate(arrival);
            Step step = new Step(type, status, row.getInt("AGGREGATE_VERSION"),
                    row.getObject("OCCURRED_AT", OffsetDateTime.class).toInstant(),
                    operation, attempt, arrival, delay);
            if (onlyDriver == null || onlyDriver.equals(row.getString("DRIVER_ID"))) {
                visible.add(step);
            }
            return steps.add(step);
        }, args);
        if (visible.isEmpty()) {
            throw new DeliveryNotFoundException(id);
        }
        Collections.reverse(visible);
        return new History(id, List.copyOf(visible));
    }

    // Both SQL statements see the same Oracle snapshot even during concurrent cancellations.
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public Page list(Reader reader, DeliveryFilter filter) {
        if (!reader.admin() && filter.clientId() != null) {
            throw new IllegalArgumentException("Only administrators can filter by client");
        }
        if (!reader.admin() && filter.driverId() != null) {
            throw new IllegalArgumentException("Only administrators can filter by driver");
        }
        StringBuilder sql = new StringBuilder(TABLES).append(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        String client = reader.admin() ? filter.clientId() : reader.subject();
        if (client != null) {
            sql.append(" AND CLIENT_ID = ?");
            params.add(client);
        }
        if (filter.driverId() != null) {
            sql.append(" AND d.DRIVER_ID = ?");
            params.add(filter.driverId().toString());
        }
        switch (filter.tab()) {
            case ACTIVE -> sql.append(" AND STATUS IN ('REQUESTED', 'SCHEDULED', 'PICKING_UP', 'IN_TRANSIT')");
            case HISTORY -> sql.append(" AND STATUS IN ('DELIVERED', 'FAILED', 'CANCELLED')");
            case ALL -> { }
        }
        if (!filter.statuses().isEmpty()) {
            sql.append(" AND STATUS IN (")
                    .append(String.join(",", Collections.nCopies(filter.statuses().size(), "?")))
                    .append(")");
            filter.statuses().forEach(status -> params.add(status.name()));
        }
        if (filter.createdFrom() != null) {
            sql.append(" AND CREATED_AT >= ?");
            params.add(filter.createdFrom().atOffset(ZoneOffset.UTC));
        }
        if (filter.createdTo() != null) {
            sql.append(" AND CREATED_AT <= ?");
            params.add(filter.createdTo().atOffset(ZoneOffset.UTC));
        }
        if (!filter.search().isEmpty()) {
            sql.append("""
                     AND (INSTR(LOWER(PUBLIC_REFERENCE), LOWER(?)) > 0
                       OR INSTR(LOWER(PICKUP_ADDRESS), LOWER(?)) > 0
                       OR INSTR(LOWER(DESTINATION_ADDRESS), LOWER(?)) > 0)
                    """);
            params.addAll(Collections.nCopies(3, filter.search()));
        }
        long total = jdbc.queryForObject("SELECT COUNT(*)" + sql, Long.class, params.toArray());
        long offset = (long) filter.page() * filter.size();
        List<DeliveryView> rows = List.of();
        if (offset < total) {
            sql.append(" ORDER BY CREATED_AT ")
                    .append("createdAt,asc".equals(filter.sort()) ? "ASC" : "DESC")
                    .append(", DELIVERY_ID ASC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY");
            params.add(offset);
            params.add(filter.size());
            // The list names the driver for an administrator only. A client opens the detail.
            RowMapper<DeliveryView> mapper = reader.admin()
                    ? (row, index) -> mapWithDriver(row, index, true) : DeliveryQueries::map;
            rows = jdbc.query(COLUMNS + sql, mapper, params.toArray());
        }
        return new Page(rows, filter.page(), filter.size(), total,
                (total + filter.size() - 1) / filter.size());
    }

    private static DeliveryView mapWithDriver(ResultSet row, int index, boolean fullName)
            throws SQLException {
        String firstName = row.getString("FIRST_NAME");
        var view = map(row, index);
        return firstName == null ? view : view.withDriver(AssignedDriver.of(
                firstName, row.getString("LAST_NAME"), row.getString("PHONE_NUMBER"),
                row.getString("VEHICLE_BRAND"), row.getString("VEHICLE_MODEL"), fullName));
    }

    private static DeliveryView map(ResultSet row, int index) throws SQLException {
        String reason = row.getString("CANCEL_REASON");
        String driver = row.getString("DRIVER_ID");
        DeliveryAssignment assignment = driver == null ? null : new DeliveryAssignment(
                UUID.fromString(driver), UUID.fromString(row.getString("ROUTE_ID")));
        return new DeliveryView(UUID.fromString(row.getString("DELIVERY_ID")),
                row.getString("PUBLIC_REFERENCE"), row.getString("CLIENT_ID"),
                JSON.readValue(row.getString("PICKUP_JSON"), DeliveryPoint.class),
                JSON.readValue(row.getString("DESTINATION_JSON"), DeliveryPoint.class),
                JSON.readValue(row.getString("PARCEL_JSON"), Parcel.class),
                Money.mad(row.getBigDecimal("PRICE_MAD")),
                DeliveryStatus.valueOf(row.getString("STATUS")),
                reason == null ? null : new CancellationDetails(CancellationReason.valueOf(reason),
                        row.getString("CANCEL_COMMENT")),
                row.getInt("AGGREGATE_VERSION"),
                row.getObject("CREATED_AT", OffsetDateTime.class).toInstant(),
                row.getObject("UPDATED_AT", OffsetDateTime.class).toInstant(), assignment, null);
    }
}

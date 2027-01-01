package com.logiflow.driver.infrastructure.persistence.transfer;

import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcTransferStore implements TransferStore {

    // The pickup of the mission of the receiver is the meeting point.
    private static final String SELECT = """
            SELECT
                f.DELIVERY_ID, f.DELIVERY_REFERENCE, i.INCIDENT_REFERENCE,
                t.OPENED_AT, t.HANDED_OVER_AT, t.RECEIVED_AT, t.RESUMED_AT,
                f.PARCEL_CATEGORY, f.PARCEL_WEIGHT_KG, f.PARCEL_FRAGILE,
                f.DRIVER_ID AS FROM_DRIVER_ID, fd.FIRST_NAME AS FROM_FIRST_NAME,
                fd.LAST_NAME AS FROM_LAST_NAME, f.ROUTE_REFERENCE AS FROM_ROUTE,
                r.MISSION_ID AS TO_MISSION_ID, rd.FIRST_NAME AS TO_FIRST_NAME,
                rd.LAST_NAME AS TO_LAST_NAME, r.ROUTE_REFERENCE AS TO_ROUTE,
                r.PICKUP_STREET, r.PICKUP_CITY, r.PICKUP_POSTAL_CODE, r.PICKUP_COUNTRY_CODE,
                r.PICKUP_LATITUDE, r.PICKUP_LONGITUDE
            FROM TRANSFERS t
            JOIN INCIDENTS i ON i.INCIDENT_ID = t.INCIDENT_ID
            JOIN MISSIONS f ON f.MISSION_ID = t.FROM_MISSION_ID
            JOIN DRIVERS fd ON fd.DRIVER_ID = f.DRIVER_ID
            LEFT JOIN MISSIONS r ON r.MISSION_ID = t.TO_MISSION_ID
            LEFT JOIN DRIVERS rd ON rd.DRIVER_ID = r.DRIVER_ID
            WHERE (f.DRIVER_ID = ? OR r.DRIVER_ID = ?)
            """;

    // The parcel is still with the sender while the mission of the sender is open.
    private static final String SELECT_PENDING = SELECT + """
              AND f.STATUS = 'ACKNOWLEDGED'
            ORDER BY t.OPENED_AT, f.DELIVERY_REFERENCE
            """;

    private static final String SELECT_LATEST = SELECT + """
              AND f.DELIVERY_ID = ?
            ORDER BY t.OPENED_AT DESC, t.TRANSFER_ID
            FETCH FIRST 1 ROW ONLY
            """;

    // Always the same order, like the candidates of an assignment.
    private static final String SELECT_DRIVERS = """
            SELECT DISTINCT m.DRIVER_ID
            FROM TRANSFERS t
            JOIN MISSIONS m ON m.MISSION_ID IN (t.FROM_MISSION_ID, t.TO_MISSION_ID)
            WHERE m.DELIVERY_ID = ?
              AND t.RECEIVED_AT IS NULL
            ORDER BY m.DRIVER_ID
            """;

    private final JdbcTemplate jdbcTemplate;
    private final DriverStore drivers;
    private final AssignmentStore assignments;

    public JdbcTransferStore(
            JdbcTemplate jdbcTemplate, DriverStore drivers, AssignmentStore assignments
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.drivers = drivers;
        this.assignments = assignments;
    }

    @Override
    public List<Transfer> findPending(UUID driverId) {
        String id = driverId.toString();
        return jdbcTemplate.query(SELECT_PENDING,
                (resultSet, rowNumber) -> mapTransfer(resultSet, id), id, id);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID deliveryId) {
        // Same lock as the delivery events and the search for another driver.
        jdbcTemplate.queryForList(
                "SELECT DELIVERY_ID FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ? FOR UPDATE",
                String.class, deliveryId.toString());
        jdbcTemplate.queryForList(SELECT_DRIVERS, String.class, deliveryId.toString())
                .forEach(id -> drivers.lock(UUID.fromString(id)));
    }

    @Override
    public Optional<Transfer> find(UUID driverId, UUID deliveryId) {
        String id = driverId.toString();
        return jdbcTemplate.query(SELECT_LATEST,
                (resultSet, rowNumber) -> mapTransfer(resultSet, id),
                id, id, deliveryId.toString()).stream().findFirst();
    }

    @Override
    public boolean awaitsAcknowledgement(UUID driverId) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM MISSIONS
                WHERE DRIVER_ID = ? AND STATUS = 'INCOMING' AND ACKNOWLEDGED_AT IS NULL
                """, Integer.class, driverId.toString()) > 0;
    }

    @Override
    public void confirmHandover(UUID deliveryId, Instant at) {
        assignments.handOver(deliveryId, at);
    }

    @Override
    public Receipt confirmReceipt(UUID deliveryId, Instant at) {
        return assignments.takeOver(deliveryId, at);
    }

    private static Transfer mapTransfer(ResultSet resultSet, String driverId) throws SQLException {

        boolean assigned = resultSet.getString("TO_MISSION_ID") != null;
        Instant handedOverAt = instant(resultSet, "HANDED_OVER_AT");
        Instant receivedAt = instant(resultSet, "RECEIVED_AT");

        return new Transfer(
                UUID.fromString(resultSet.getString("DELIVERY_ID")),
                resultSet.getString("DELIVERY_REFERENCE"),
                resultSet.getString("INCIDENT_REFERENCE"),
                driverId.equals(resultSet.getString("FROM_DRIVER_ID"))
                        ? Transfer.Role.SENDER : Transfer.Role.RECEIVER,
                status(assigned, handedOverAt, receivedAt),
                mapParty(resultSet, "FROM"),
                assigned ? mapParty(resultSet, "TO") : null,
                assigned ? mapMeetingPoint(resultSet) : null,
                new Mission.Parcel(
                        resultSet.getString("PARCEL_CATEGORY"),
                        resultSet.getBigDecimal("PARCEL_WEIGHT_KG"),
                        resultSet.getBoolean("PARCEL_FRAGILE")),
                instant(resultSet, "OPENED_AT"), handedOverAt, receivedAt,
                instant(resultSet, "RESUMED_AT"));
    }

    private static Transfer.Status status(
            boolean assigned, Instant handedOverAt, Instant receivedAt
    ) {
        if (receivedAt != null) {
            return Transfer.Status.COMPLETED;
        }
        if (handedOverAt != null) {
            return Transfer.Status.AWAITING_RECEIPT;
        }
        return assigned ? Transfer.Status.AWAITING_HANDOVER : Transfer.Status.AWAITING_DRIVER;
    }

    private static Instant instant(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Transfer.Party mapParty(ResultSet resultSet, String prefix) throws SQLException {
        return new Transfer.Party(
                resultSet.getString(prefix + "_FIRST_NAME"),
                resultSet.getString(prefix + "_LAST_NAME"),
                resultSet.getString(prefix + "_ROUTE"));
    }

    private static Mission.Address mapMeetingPoint(ResultSet resultSet) throws SQLException {
        return new Mission.Address(
                resultSet.getString("PICKUP_STREET"),
                resultSet.getString("PICKUP_CITY"),
                resultSet.getString("PICKUP_POSTAL_CODE"),
                resultSet.getString("PICKUP_COUNTRY_CODE"),
                resultSet.getBigDecimal("PICKUP_LATITUDE"),
                resultSet.getBigDecimal("PICKUP_LONGITUDE"));
    }
}

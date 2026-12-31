package com.logiflow.driver.infrastructure.persistence.transfer;

import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.transfer.TransferStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcTransferStore implements TransferStore {

    // The parcel is still with the sender while the mission of the sender is open.
    // The pickup of the INCOMING mission is the meeting point.
    private static final String SELECT_PENDING = """
            SELECT
                f.DELIVERY_ID, f.DELIVERY_REFERENCE, i.INCIDENT_REFERENCE, t.OPENED_AT,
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
            WHERE f.STATUS = 'ACKNOWLEDGED'
              AND (f.DRIVER_ID = ? OR r.DRIVER_ID = ?)
            ORDER BY t.OPENED_AT, f.DELIVERY_REFERENCE
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcTransferStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<Transfer> findPending(UUID driverId) {
        String id = driverId.toString();
        return jdbcTemplate.query(SELECT_PENDING,
                (resultSet, rowNumber) -> mapTransfer(resultSet, id), id, id);
    }

    private static Transfer mapTransfer(ResultSet resultSet, String driverId) throws SQLException {

        boolean assigned = resultSet.getString("TO_MISSION_ID") != null;

        return new Transfer(
                UUID.fromString(resultSet.getString("DELIVERY_ID")),
                resultSet.getString("DELIVERY_REFERENCE"),
                resultSet.getString("INCIDENT_REFERENCE"),
                driverId.equals(resultSet.getString("FROM_DRIVER_ID"))
                        ? Transfer.Role.SENDER : Transfer.Role.RECEIVER,
                assigned ? Transfer.Status.AWAITING_HANDOVER : Transfer.Status.AWAITING_DRIVER,
                mapParty(resultSet, "FROM"),
                assigned ? mapParty(resultSet, "TO") : null,
                assigned ? mapMeetingPoint(resultSet) : null,
                new Mission.Parcel(
                        resultSet.getString("PARCEL_CATEGORY"),
                        resultSet.getBigDecimal("PARCEL_WEIGHT_KG"),
                        resultSet.getBoolean("PARCEL_FRAGILE")),
                resultSet.getObject("OPENED_AT", OffsetDateTime.class).toInstant());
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

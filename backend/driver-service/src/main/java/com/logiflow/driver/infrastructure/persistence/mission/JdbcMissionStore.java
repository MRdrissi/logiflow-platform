package com.logiflow.driver.infrastructure.persistence.mission;

import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.mission.MissionStatus;
import com.logiflow.driver.domain.repository.mission.MissionStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcMissionStore implements MissionStore {

    // A delivery may come back to a driver who already had it: rank 1 is the latest.
    private static final String SELECT_LATEST = """
            SELECT *
            FROM (
                SELECT
                    m.*,
                    ROW_NUMBER() OVER (
                        PARTITION BY m.DELIVERY_ID
                        ORDER BY m.ASSIGNED_AT DESC, m.MISSION_ID
                    ) AS ASSIGNMENT_RANK
                FROM MISSIONS m
                WHERE m.DRIVER_ID = ?
            )
            WHERE ASSIGNMENT_RANK = 1
            """;

    private static final String SELECT_CURRENT = SELECT_LATEST + """
              AND (STATUS IN ('ASSIGNED', 'ACKNOWLEDGED') OR ROUTE_DATE >= ?)
            ORDER BY PICKUP_START_AT, DELIVERY_REFERENCE
            """;

    private static final String SELECT_ONE = SELECT_LATEST + "  AND DELIVERY_ID = ?";

    private static final String LOCK_ASSIGNED = """
            SELECT MISSION_ID
            FROM MISSIONS
            WHERE DRIVER_ID = ?
              AND DELIVERY_ID = ?
              AND STATUS = 'ASSIGNED'
            FOR UPDATE
            """;

    private static final String ACKNOWLEDGE = """
            UPDATE MISSIONS
            SET STATUS = 'ACKNOWLEDGED',
                ACKNOWLEDGED_AT = ?
            WHERE MISSION_ID = ?
            """;

    private static final String ACKNOWLEDGE_TRANSFER = """
            UPDATE MISSIONS
            SET ACKNOWLEDGED_AT = ?
            WHERE DRIVER_ID = ?
              AND DELIVERY_ID = ?
              AND STATUS = 'INCOMING'
              AND ACKNOWLEDGED_AT IS NULL
            """;

    private static final String SELECT_READY = """
            SELECT m.MISSION_ID, r.ROUTE_ID
            FROM MISSIONS m
            JOIN ROUTES r ON r.ROUTE_REFERENCE = m.ROUTE_REFERENCE
            WHERE m.DRIVER_ID = ?
              AND m.DELIVERY_ID = ?
              AND m.STATUS = 'ACKNOWLEDGED'
              AND m.%s IS NULL
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcMissionStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<Mission> findCurrent(UUID driverId, LocalDate today) {
        return jdbcTemplate.query(SELECT_CURRENT,
                (resultSet, rowNumber) -> mapMission(resultSet),
                driverId.toString(), Date.valueOf(today));
    }

    @Override
    public Optional<Mission> find(UUID driverId, UUID deliveryId) {
        return jdbcTemplate.query(SELECT_ONE,
                (resultSet, rowNumber) -> mapMission(resultSet),
                driverId.toString(), deliveryId.toString()).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> acknowledge(UUID driverId, UUID deliveryId, Instant acknowledgedAt) {

        Optional<String> missionId = jdbcTemplate.queryForList(LOCK_ASSIGNED, String.class,
                driverId.toString(), deliveryId.toString()).stream().findFirst();

        missionId.ifPresent(id -> jdbcTemplate.update(ACKNOWLEDGE, statement -> {
            statement.setObject(1, acknowledgedAt.atOffset(ZoneOffset.UTC),
                    Types.TIMESTAMP_WITH_TIMEZONE);
            statement.setString(2, id);
        }));

        return missionId.map(UUID::fromString);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void acknowledgeTransfer(UUID driverId, UUID deliveryId, Instant acknowledgedAt) {
        jdbcTemplate.update(ACKNOWLEDGE_TRANSFER, acknowledgedAt.atOffset(ZoneOffset.UTC),
                driverId.toString(), deliveryId.toString());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Departure requestPickup(UUID driverId, UUID deliveryId, Instant requestedAt) {
        return request("PICKUP_REQUESTED_AT", driverId, deliveryId, requestedAt);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Departure requestDropOff(UUID driverId, UUID deliveryId, Instant requestedAt) {
        return request("DROP_OFF_REQUESTED_AT", driverId, deliveryId, requestedAt);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Departure requestReturn(UUID driverId, UUID deliveryId, Instant requestedAt) {
        return request("RETURN_REQUESTED_AT", driverId, deliveryId, requestedAt);
    }

    private Departure request(String column, UUID driverId, UUID deliveryId, Instant requestedAt) {

        Departure departure = jdbcTemplate.queryForObject(SELECT_READY.formatted(column),
                (resultSet, rowNumber) -> new Departure(
                        UUID.fromString(resultSet.getString("MISSION_ID")),
                        UUID.fromString(resultSet.getString("ROUTE_ID"))),
                driverId.toString(), deliveryId.toString());

        jdbcTemplate.update("UPDATE MISSIONS SET " + column + " = ? WHERE MISSION_ID = ?",
                requestedAt.atOffset(ZoneOffset.UTC), departure.missionId().toString());

        return departure;
    }

    private static Mission mapMission(ResultSet resultSet) throws SQLException {
        return new Mission(
                UUID.fromString(resultSet.getString("DELIVERY_ID")),
                resultSet.getString("DELIVERY_REFERENCE"),
                MissionStatus.valueOf(resultSet.getString("STATUS")),
                new Mission.Route(
                        resultSet.getString("ROUTE_REFERENCE"),
                        resultSet.getDate("ROUTE_DATE").toLocalDate()),
                mapStop(resultSet, "PICKUP"),
                mapStop(resultSet, "DESTINATION"),
                new Mission.Parcel(
                        resultSet.getString("PARCEL_CATEGORY"),
                        resultSet.getBigDecimal("PARCEL_WEIGHT_KG"),
                        resultSet.getBoolean("PARCEL_FRAGILE")),
                instant(resultSet, "ASSIGNED_AT"),
                instant(resultSet, "ACKNOWLEDGED_AT"),
                instant(resultSet, "PICKUP_REQUESTED_AT"),
                instant(resultSet, "PICKUP_STARTED_AT"),
                instant(resultSet, "PICKUP_REACHED_AT"),
                instant(resultSet, "DROP_OFF_REQUESTED_AT"),
                instant(resultSet, "DROP_OFF_STARTED_AT"),
                instant(resultSet, "DROP_OFF_REACHED_AT"),
                instant(resultSet, "RETURN_REQUIRED_AT"),
                instant(resultSet, "RETURN_REQUESTED_AT"),
                instant(resultSet, "RETURN_STARTED_AT"),
                instant(resultSet, "RETURN_REACHED_AT"),
                instant(resultSet, "COMPLETED_AT"),
                instant(resultSet, "REMOVED_AT"),
                resultSet.getInt("FAILED_ATTEMPTS"),
                instant(resultSet, "NEXT_ATTEMPT_AT"));
    }

    // Both stops have the same columns, with their own prefix.
    static Mission.Stop mapStop(ResultSet resultSet, String prefix) throws SQLException {
        return new Mission.Stop(
                mapAddress(resultSet, prefix),
                new Mission.TimeWindow(
                        instant(resultSet, prefix + "_START_AT"),
                        instant(resultSet, prefix + "_END_AT")));
    }

    static Mission.Address mapAddress(ResultSet resultSet, String prefix) throws SQLException {
        return new Mission.Address(
                resultSet.getString(prefix + "_STREET"),
                resultSet.getString(prefix + "_CITY"),
                resultSet.getString(prefix + "_POSTAL_CODE"),
                resultSet.getString(prefix + "_COUNTRY_CODE"),
                resultSet.getBigDecimal(prefix + "_LATITUDE"),
                resultSet.getBigDecimal(prefix + "_LONGITUDE"));
    }

    static Instant instant(ResultSet resultSet, String column) throws SQLException {

        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);

        return value == null ? null : value.toInstant();
    }
}

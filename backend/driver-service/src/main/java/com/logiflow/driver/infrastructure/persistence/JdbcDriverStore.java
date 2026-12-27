package com.logiflow.driver.infrastructure.persistence;

import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.driver.RegistrationNumberAlreadyUsedException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DriverStore;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcDriverStore implements DriverStore {

    private static final String INSERT = """
            INSERT INTO DRIVERS (
                DRIVER_ID,
                FIRST_NAME,
                LAST_NAME,
                EMAIL,
                PHONE_NUMBER,
                DEPOT_CODE,
                VEHICLE_TYPE,
                VEHICLE_BRAND,
                VEHICLE_MODEL,
                REGISTRATION_NUMBER,
                ACCOUNT_STATUS,
                AVAILABILITY,
                PROFILE_VERSION,
                CREATED_AT,
                UPDATED_AT
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT = """
            SELECT
                d.*,
                p.NAME AS DEPOT_NAME,
                p.CITY AS DEPOT_CITY,
                p.LATITUDE,
                p.LONGITUDE
            FROM DRIVERS d
            JOIN DEPOTS p ON p.CODE = d.DEPOT_CODE
            WHERE d.DRIVER_ID = ?
            """;

    private static final String LOCK = SELECT + " FOR UPDATE OF d.DRIVER_ID";

    private static final String UPDATE = """
            UPDATE DRIVERS
            SET FIRST_NAME = ?,
                LAST_NAME = ?,
                EMAIL = ?,
                PHONE_NUMBER = ?,
                DEPOT_CODE = ?,
                VEHICLE_TYPE = ?,
                VEHICLE_BRAND = ?,
                VEHICLE_MODEL = ?,
                REGISTRATION_NUMBER = ?,
                ACCOUNT_STATUS = ?,
                PROFILE_VERSION = ?,
                UPDATED_AT = ?
            WHERE DRIVER_ID = ?
            """;

    private static final String SELECT_ACCOUNT = """
            SELECT ACCOUNT_ID
            FROM DRIVERS
            WHERE DRIVER_ID = ?
              AND ACCOUNT_ID IS NOT NULL
            """;

    private static final String LINK_ACCOUNT = """
            UPDATE DRIVERS
            SET ACCOUNT_ID = ?
            WHERE DRIVER_ID = ?
            """;

    private static final String MARK_SENT = """
            UPDATE DRIVERS
            SET ACCOUNT_STATUS = 'SENT'
            WHERE DRIVER_ID = ?
              AND ACCOUNT_STATUS = 'PENDING'
            """;

    private static final String DELETE = """
            DELETE FROM DRIVERS
            WHERE DRIVER_ID = ?
              AND ACCOUNT_ID IS NULL
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcDriverStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void insert(Driver driver) {
        try {
            jdbcTemplate.update(INSERT, statement -> {
                statement.setString(1, driver.id().toString());
                statement.setString(2, driver.identity().firstName());
                statement.setString(3, driver.identity().lastName());
                statement.setString(4, driver.identity().email());
                statement.setString(5, driver.identity().phoneNumber());
                statement.setString(6, driver.depot().code());
                statement.setString(7, driver.vehicle().type().name());
                statement.setString(8, driver.vehicle().brand());
                statement.setString(9, driver.vehicle().model());
                statement.setString(10, driver.vehicle().registrationNumber());
                statement.setString(11, driver.accountStatus().name());
                statement.setString(12, driver.availability().name());
                statement.setInt(13, driver.version());
                statement.setObject(14, driver.createdAt().atOffset(ZoneOffset.UTC),
                        Types.TIMESTAMP_WITH_TIMEZONE);
                statement.setObject(15, driver.updatedAt().atOffset(ZoneOffset.UTC),
                        Types.TIMESTAMP_WITH_TIMEZONE);
            });
        } catch (DataIntegrityViolationException violation) {
            throw translate(violation);
        }
    }

    // The unique constraints decide, so two simultaneous requests cannot both succeed.
    private static RuntimeException translate(DataIntegrityViolationException violation) {

        String message = String.valueOf(violation.getMostSpecificCause().getMessage());

        if (message.contains("UQ_DRIVERS_EMAIL")) {
            return new EmailAlreadyUsedException();
        }
        if (message.contains("UQ_DRIVERS_REGISTRATION")) {
            return new RegistrationNumberAlreadyUsedException();
        }
        return violation;
    }

    @Override
    public Optional<Driver> find(UUID id) {
        return jdbcTemplate.query(SELECT,
                (resultSet, rowNumber) -> mapDriver(resultSet), id.toString()).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Driver> lock(UUID id) {
        return jdbcTemplate.query(LOCK,
                (resultSet, rowNumber) -> mapDriver(resultSet), id.toString()).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void update(Driver driver) {
        try {
            jdbcTemplate.update(UPDATE, statement -> {
                statement.setString(1, driver.identity().firstName());
                statement.setString(2, driver.identity().lastName());
                statement.setString(3, driver.identity().email());
                statement.setString(4, driver.identity().phoneNumber());
                statement.setString(5, driver.depot().code());
                statement.setString(6, driver.vehicle().type().name());
                statement.setString(7, driver.vehicle().brand());
                statement.setString(8, driver.vehicle().model());
                statement.setString(9, driver.vehicle().registrationNumber());
                statement.setString(10, driver.accountStatus().name());
                statement.setInt(11, driver.version());
                statement.setObject(12, driver.updatedAt().atOffset(ZoneOffset.UTC),
                        Types.TIMESTAMP_WITH_TIMEZONE);
                statement.setString(13, driver.id().toString());
            });
        } catch (DataIntegrityViolationException violation) {
            throw translate(violation);
        }
    }

    @Override
    public Optional<String> findAccountId(UUID id) {
        return jdbcTemplate.queryForList(SELECT_ACCOUNT, String.class, id.toString())
                .stream().findFirst();
    }

    @Override
    public void linkAccount(UUID id, String accountId) {
        jdbcTemplate.update(LINK_ACCOUNT, accountId, id.toString());
    }

    @Override
    public void markInvitationSent(UUID id) {
        jdbcTemplate.update(MARK_SENT, id.toString());
    }

    @Override
    public void deleteWithoutAccount(UUID id) {
        jdbcTemplate.update(DELETE, id.toString());
    }

    private static Driver mapDriver(ResultSet resultSet) throws SQLException {
        return new Driver(
                UUID.fromString(resultSet.getString("DRIVER_ID")),
                new Driver.Identity(
                        resultSet.getString("FIRST_NAME"),
                        resultSet.getString("LAST_NAME"),
                        resultSet.getString("EMAIL"),
                        resultSet.getString("PHONE_NUMBER")),
                JdbcDepotStore.mapDepot(resultSet),
                new Vehicle(
                        VehicleType.valueOf(resultSet.getString("VEHICLE_TYPE")),
                        resultSet.getString("VEHICLE_BRAND"),
                        resultSet.getString("VEHICLE_MODEL"),
                        resultSet.getString("REGISTRATION_NUMBER")),
                AccountStatus.valueOf(resultSet.getString("ACCOUNT_STATUS")),
                Availability.valueOf(resultSet.getString("AVAILABILITY")),
                resultSet.getInt("PROFILE_VERSION"),
                resultSet.getObject("CREATED_AT", OffsetDateTime.class).toInstant(),
                resultSet.getObject("UPDATED_AT", OffsetDateTime.class).toInstant()
        );
    }
}

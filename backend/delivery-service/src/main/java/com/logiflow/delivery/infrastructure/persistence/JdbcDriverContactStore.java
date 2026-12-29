package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.model.valueobjects.DriverContact;
import com.logiflow.delivery.domain.repository.DriverContactStore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
class JdbcDriverContactStore implements DriverContactStore {
    private final JdbcTemplate jdbc;

    JdbcDriverContactStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(DriverContact contact) {
        if (update(contact)) return;
        try {
            jdbc.update("""
                    INSERT INTO DRIVER_CONTACTS (DRIVER_ID, PROFILE_VERSION, FIRST_NAME, LAST_NAME,
                        PHONE_NUMBER, VEHICLE_BRAND, VEHICLE_MODEL, ACCOUNT_ID)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, contact.driverId().toString(), contact.version(), contact.firstName(),
                    contact.lastName(), contact.phoneNumber(), contact.vehicleBrand(),
                    contact.vehicleModel(), contact.accountId());
        } catch (DuplicateKeyException known) {
            // Either this version is not newer, or another instance has just inserted the row.
            update(contact);
        }
    }

    @Override
    public Optional<UUID> findDriverId(String accountId) {
        return jdbc.queryForList("SELECT DRIVER_ID FROM DRIVER_CONTACTS WHERE ACCOUNT_ID = ?",
                String.class, accountId).stream().findFirst().map(UUID::fromString);
    }

    private boolean update(DriverContact contact) {
        return jdbc.update("""
                UPDATE DRIVER_CONTACTS SET PROFILE_VERSION = ?, FIRST_NAME = ?, LAST_NAME = ?,
                    PHONE_NUMBER = ?, VEHICLE_BRAND = ?, VEHICLE_MODEL = ?,
                    ACCOUNT_ID = COALESCE(?, ACCOUNT_ID)
                WHERE DRIVER_ID = ? AND PROFILE_VERSION < ?
                """, contact.version(), contact.firstName(), contact.lastName(),
                contact.phoneNumber(), contact.vehicleBrand(), contact.vehicleModel(),
                contact.accountId(), contact.driverId().toString(), contact.version()) == 1;
    }
}

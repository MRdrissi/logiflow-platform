package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.model.valueobjects.DriverContact;
import com.logiflow.delivery.domain.repository.DriverContactStore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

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
                        PHONE_NUMBER, VEHICLE_BRAND, VEHICLE_MODEL)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, contact.driverId().toString(), contact.version(), contact.firstName(),
                    contact.lastName(), contact.phoneNumber(), contact.vehicleBrand(),
                    contact.vehicleModel());
        } catch (DuplicateKeyException known) {
            // Either this version is not newer, or another instance has just inserted the row.
            update(contact);
        }
    }

    private boolean update(DriverContact contact) {
        return jdbc.update("""
                UPDATE DRIVER_CONTACTS SET PROFILE_VERSION = ?, FIRST_NAME = ?, LAST_NAME = ?,
                    PHONE_NUMBER = ?, VEHICLE_BRAND = ?, VEHICLE_MODEL = ?
                WHERE DRIVER_ID = ? AND PROFILE_VERSION < ?
                """, contact.version(), contact.firstName(), contact.lastName(),
                contact.phoneNumber(), contact.vehicleBrand(), contact.vehicleModel(),
                contact.driverId().toString(), contact.version()) == 1;
    }
}

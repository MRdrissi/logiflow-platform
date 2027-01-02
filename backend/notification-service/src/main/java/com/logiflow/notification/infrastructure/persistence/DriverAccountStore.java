package com.logiflow.notification.infrastructure.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class DriverAccountStore {

    private final JdbcTemplate jdbc;

    DriverAccountStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // An older version changes nothing. One thread reads the driver queue.
    public void save(UUID driver, int version, String accountId) {
        jdbc.update("""
                MERGE INTO DRIVER_ACCOUNTS a
                USING (SELECT ? AS DRIVER_ID, ? AS PROFILE_VERSION, ? AS ACCOUNT_ID FROM DUAL) n
                ON (a.DRIVER_ID = n.DRIVER_ID)
                WHEN MATCHED THEN UPDATE SET a.PROFILE_VERSION = n.PROFILE_VERSION, a.ACCOUNT_ID = n.ACCOUNT_ID
                    WHERE a.PROFILE_VERSION < n.PROFILE_VERSION
                WHEN NOT MATCHED THEN INSERT (DRIVER_ID, PROFILE_VERSION, ACCOUNT_ID)
                    VALUES (n.DRIVER_ID, n.PROFILE_VERSION, n.ACCOUNT_ID)
                """, driver.toString(), version, accountId);
    }

    public Optional<String> find(String driverId) {
        return jdbc.queryForList("SELECT ACCOUNT_ID FROM DRIVER_ACCOUNTS WHERE DRIVER_ID = ?",
                String.class, driverId).stream().findFirst();
    }
}

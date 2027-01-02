package com.logiflow.tracking.infrastructure.persistence.route;

import com.logiflow.tracking.domain.model.eta.Stop;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

// Changes require the lock of the driver, in the transaction of the caller.
@Repository
public class DelayAlertStore {

    private final JdbcTemplate jdbc;

    DelayAlertStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Zero without an open alert.
    public int level(UUID deliveryId, Stop.Type type) {
        return jdbc.query("SELECT ALERT_LEVEL FROM DELAY_ALERTS WHERE DELIVERY_ID = ? AND STOP_TYPE = ?",
                (row, index) -> row.getInt(1), deliveryId.toString(), type.name()).stream().findFirst().orElse(0);
    }

    public void raise(UUID deliveryId, Stop.Type type, int level) {
        int known = jdbc.update("UPDATE DELAY_ALERTS SET ALERT_LEVEL = ? WHERE DELIVERY_ID = ? AND STOP_TYPE = ?",
                level, deliveryId.toString(), type.name());
        if (known == 0) {
            jdbc.update("INSERT INTO DELAY_ALERTS (DELIVERY_ID, STOP_TYPE, ALERT_LEVEL) VALUES (?, ?, ?)",
                    deliveryId.toString(), type.name(), level);
        }
    }

    public void lift(UUID deliveryId, Stop.Type type) {
        jdbc.update("DELETE FROM DELAY_ALERTS WHERE DELIVERY_ID = ? AND STOP_TYPE = ?",
                deliveryId.toString(), type.name());
    }

    // A stop that is done or abandoned is no longer a forecast.
    public void deleteFinished() {
        jdbc.update("""
                DELETE FROM DELAY_ALERTS a
                WHERE EXISTS (SELECT 1 FROM TRACKED_DELIVERIES d
                        WHERE d.DELIVERY_ID = a.DELIVERY_ID AND d.STATUS = 'ENDED')
                   OR EXISTS (SELECT 1 FROM TRACKED_STOPS s WHERE s.DELIVERY_ID = a.DELIVERY_ID
                        AND s.STOP_TYPE = a.STOP_TYPE AND s.COMPLETED_AT IS NOT NULL)
                """);
    }
}

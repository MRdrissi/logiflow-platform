package com.logiflow.driver.infrastructure.persistence.assignment;

import com.logiflow.driver.domain.model.assignment.DelayedReturn;
import com.logiflow.driver.domain.repository.assignment.DelayedReturnStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
class JdbcDelayedReturnStore implements DelayedReturnStore {

    private final JdbcTemplate jdbc;

    JdbcDelayedReturnStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<DelayedReturn> findAll(Instant now) {
        var today = now.atZone(DeliveryJob.ROUTE_ZONE).toLocalDate().atStartOfDay(DeliveryJob.ROUTE_ZONE);
        return jdbc.query("""
                SELECT m.DELIVERY_ID, m.DELIVERY_REFERENCE, m.RETURN_CITY, m.DRIVER_ID,
                    d.FIRST_NAME, d.LAST_NAME, m.RETURN_REQUIRED_AT, m.FAILED_ATTEMPTS, m.NEXT_ATTEMPT_AT
                FROM MISSIONS m JOIN DRIVERS d ON d.DRIVER_ID = m.DRIVER_ID
                WHERE m.STATUS = 'ACKNOWLEDGED' AND m.RETURN_REQUIRED_AT IS NOT NULL
                  AND (m.FAILED_ATTEMPTS >= 2 OR m.RETURN_REQUIRED_AT < ?)
                ORDER BY m.RETURN_REQUIRED_AT, m.DELIVERY_ID
                FETCH FIRST 100 ROWS ONLY
                """, (rs, n) -> {
            var next = rs.getObject("NEXT_ATTEMPT_AT", OffsetDateTime.class);
            return new DelayedReturn(UUID.fromString(rs.getString("DELIVERY_ID")),
                    rs.getString("DELIVERY_REFERENCE"), rs.getString("RETURN_CITY"),
                    new DelayedReturn.Holder(UUID.fromString(rs.getString("DRIVER_ID")),
                            rs.getString("FIRST_NAME"), rs.getString("LAST_NAME")),
                    rs.getObject("RETURN_REQUIRED_AT", OffsetDateTime.class).toInstant(),
                    rs.getInt("FAILED_ATTEMPTS"), next == null ? null : next.toInstant());
        }, today.toOffsetDateTime());
    }
}

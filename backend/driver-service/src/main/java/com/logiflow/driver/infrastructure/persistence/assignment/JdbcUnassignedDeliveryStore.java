package com.logiflow.driver.infrastructure.persistence.assignment;

import com.logiflow.driver.domain.model.assignment.UnassignedDelivery;
import com.logiflow.driver.domain.repository.assignment.UnassignedDeliveryStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
class JdbcUnassignedDeliveryStore implements UnassignedDeliveryStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    // A proposal is normally answered within seconds. After this time, it is an alert too.
    private static final Duration ANSWER_TIME = Duration.ofMinutes(5);
    private static final Duration MISSED_VISIBILITY = Duration.ofDays(7);

    private final JdbcTemplate jdbc;

    JdbcUnassignedDeliveryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UnassignedDelivery> findAll(Instant now) {
        return jdbc.query("""
                SELECT DELIVERY_ID, JSON_SERIALIZE(JOB RETURNING CLOB) AS JOB, WAITING_SINCE, PICKUP_END_AT
                FROM ASSIGNMENT_REQUESTS
                WHERE (STATE = 'PENDING' OR (STATE = 'PROPOSED' AND WAITING_SINCE < ?))
                  AND PICKUP_END_AT > ?
                ORDER BY PICKUP_END_AT, DELIVERY_ID
                FETCH FIRST 100 ROWS ONLY
                """, (rs, n) -> {
            var job = JSON.readValue(rs.getString("JOB"), DeliveryJob.class);
            var window = job.pickup().timeWindow();
            return new UnassignedDelivery(UUID.fromString(rs.getString("DELIVERY_ID")), job.reference(),
                    job.pickup().address().city(), window,
                    rs.getObject("WAITING_SINCE", OffsetDateTime.class).toInstant(),
                    // Later than the window after a breakdown: the search goes on all day.
                    !rs.getObject("PICKUP_END_AT", OffsetDateTime.class).toInstant().isAfter(now));
        }, utc(now.minus(ANSWER_TIME)), utc(now.minus(MISSED_VISIBILITY)));
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}

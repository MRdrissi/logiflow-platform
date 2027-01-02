package com.logiflow.notification.infrastructure.persistence;

import com.logiflow.notification.domain.model.TrackedDelivery;
import com.logiflow.notification.infrastructure.messaging.MessageEnvelope;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class TrackedDeliveryStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcTemplate jdbc;

    TrackedDeliveryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Both queues may speak about the same delivery at the same time.
    public TrackedDelivery lock(UUID delivery) {
        try {
            jdbc.update("INSERT INTO TRACKED_DELIVERIES (DELIVERY_ID) VALUES (?)", delivery.toString());
        } catch (DuplicateKeyException existing) {
            // A concurrent first message must finish before this statement can fail.
        }
        return jdbc.queryForObject("""
                SELECT LAST_VERSION, DELIVERY_REFERENCE, CLIENT_ID, DROP_OFF_END_AT, DRIVER_ID,
                    INTERRUPTED, RETURNING
                FROM TRACKED_DELIVERIES WHERE DELIVERY_ID = ? FOR UPDATE
                """, (row, n) -> map(delivery, row), delivery.toString());
    }

    private static TrackedDelivery map(UUID delivery, ResultSet row) throws SQLException {
        if (row.getInt("LAST_VERSION") == 0) return TrackedDelivery.unknown(delivery);
        String driver = row.getString("DRIVER_ID");
        return new TrackedDelivery(delivery, row.getInt("LAST_VERSION"),
                row.getString("DELIVERY_REFERENCE"), row.getString("CLIENT_ID"),
                row.getObject("DROP_OFF_END_AT", OffsetDateTime.class).toInstant(),
                driver == null ? null : UUID.fromString(driver),
                row.getBoolean("INTERRUPTED"), row.getBoolean("RETURNING"));
    }

    public void save(TrackedDelivery delivery, Instant now) {
        jdbc.update("""
                UPDATE TRACKED_DELIVERIES SET LAST_VERSION = ?, DELIVERY_REFERENCE = ?, CLIENT_ID = ?,
                    DROP_OFF_END_AT = ?, DRIVER_ID = ?, INTERRUPTED = ?, RETURNING = ?, UPDATED_AT = ?
                WHERE DELIVERY_ID = ?
                """, delivery.version(), delivery.reference(), delivery.clientId(),
                utc(delivery.dropOffEndAt()),
                delivery.driverId() == null ? null : delivery.driverId().toString(),
                delivery.interrupted() ? 1 : 0, delivery.returning() ? 1 : 0, utc(now),
                delivery.id().toString());
    }

    // The version is null for a message of the driver queue.
    public void park(MessageEnvelope message, UUID delivery, Integer version) {
        jdbc.update("""
                INSERT INTO PARKED_MESSAGES (MESSAGE_ID, DELIVERY_ID, DELIVERY_VERSION, CONTENT)
                VALUES (?, ?, ?, JSON(?))
                """, message.messageId().toString(), delivery.toString(), version,
                JSON.writeValueAsString(message));
    }

    // The same version may have been parked twice, with two message IDs.
    public Optional<MessageEnvelope> takeParked(UUID delivery, int version) {
        return take("DELIVERY_ID = ? AND DELIVERY_VERSION = ?", delivery.toString(), version)
                .stream().findFirst();
    }

    public List<MessageEnvelope> takeParkedDriverMessages(UUID delivery) {
        return take("DELIVERY_ID = ? AND DELIVERY_VERSION IS NULL", delivery.toString());
    }

    private List<MessageEnvelope> take(String condition, Object... arguments) {
        var messages = jdbc.query("SELECT JSON_SERIALIZE(CONTENT RETURNING CLOB) FROM PARKED_MESSAGES WHERE "
                + condition, (row, n) -> MessageEnvelope.parse(row.getString(1)), arguments);
        if (!messages.isEmpty()) {
            jdbc.update("DELETE FROM PARKED_MESSAGES WHERE " + condition, arguments);
        }
        return messages;
    }

    // A delivery created before this service is never known: its messages are kept for a while
    // only, in case its creation is late. The parked messages are deleted with their delivery.
    public int deleteOlderThan(Instant finished, Instant unknown) {
        return jdbc.update("""
                DELETE FROM TRACKED_DELIVERIES
                WHERE (LAST_VERSION > 0 AND UPDATED_AT < ? AND DROP_OFF_END_AT < ?)
                   OR (LAST_VERSION = 0 AND UPDATED_AT < ?)
                """, utc(finished), utc(finished), utc(unknown));
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}

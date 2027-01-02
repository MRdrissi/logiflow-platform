package com.logiflow.notification.infrastructure.persistence;

import com.logiflow.notification.domain.model.Channel;
import com.logiflow.notification.domain.model.Notification;
import com.logiflow.notification.domain.model.RecipientRole;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class NotificationStore {

    private static final int BATCH = 50;
    // Longer than a sending. After a crash, the attempt is made again at the end of it.
    private static final Duration LEASE = Duration.ofMinutes(2);

    private final JdbcTemplate jdbc;

    NotificationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Returns false when the same fact was already notified.
    public boolean save(Notification notification, Instant now) {

        var type = notification.type();
        // Nothing to send: the recipient reads it in the application.
        boolean delivered = type.channel() == Channel.IN_APP;

        try {
            jdbc.update("""
                    INSERT INTO NOTIFICATIONS (NOTIFICATION_ID, DEDUPLICATION_KEY, NOTIFICATION_TYPE,
                        RECIPIENT_ROLE, RECIPIENT_ID, CHANNEL, DELIVERY_ID, TITLE, BODY, STATUS,
                        NEXT_ATTEMPT_AT, CREATED_AT, SENT_AT)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, UUID.randomUUID().toString(), notification.deduplicationKey(), type.name(),
                    type.recipient().name(), notification.recipientId(), type.channel().name(),
                    notification.deliveryId() == null ? null : notification.deliveryId().toString(),
                    type.title(), notification.body(), delivered ? "SENT" : "PENDING",
                    delivered ? null : utc(now), utc(now), delivered ? utc(now) : null);
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    public record Pending(UUID id, RecipientRole recipientRole, String recipientId,
                          String title, String body, int attempts) {}

    public List<Pending> due(Channel channel, Instant now) {
        return jdbc.query("""
                SELECT NOTIFICATION_ID, RECIPIENT_ROLE, RECIPIENT_ID, TITLE, BODY, ATTEMPT_COUNT
                FROM NOTIFICATIONS
                WHERE CHANNEL = ? AND STATUS = 'PENDING' AND NEXT_ATTEMPT_AT <= ?
                ORDER BY NEXT_ATTEMPT_AT, CREATED_AT, NOTIFICATION_ID
                FETCH FIRST ? ROWS ONLY
                """, (row, n) -> new Pending(UUID.fromString(row.getString(1)),
                        RecipientRole.valueOf(row.getString(2)), row.getString(3), row.getString(4),
                        row.getString(5), row.getInt(6)),
                channel.name(), utc(now), BATCH);
    }

    // Saved before the sending, so that a second instance or a crash never repeats it at once.
    public boolean claim(Pending pending, Instant now) {
        return jdbc.update("""
                UPDATE NOTIFICATIONS SET ATTEMPT_COUNT = ATTEMPT_COUNT + 1, NEXT_ATTEMPT_AT = ?
                WHERE NOTIFICATION_ID = ? AND STATUS = 'PENDING' AND ATTEMPT_COUNT = ?
                """, utc(now.plus(LEASE)), pending.id().toString(), pending.attempts()) == 1;
    }

    @Transactional
    public void sent(UUID id, int attempt, Instant now) {
        jdbc.update("""
                UPDATE NOTIFICATIONS SET STATUS = 'SENT', SENT_AT = ?, NEXT_ATTEMPT_AT = NULL
                WHERE NOTIFICATION_ID = ?
                """, utc(now), id.toString());
        addAttempt(id, attempt, null, now);
    }

    @Transactional
    public void retryAt(UUID id, int attempt, String errorCode, Instant next, Instant now) {
        jdbc.update("UPDATE NOTIFICATIONS SET NEXT_ATTEMPT_AT = ? WHERE NOTIFICATION_ID = ?",
                utc(next), id.toString());
        addAttempt(id, attempt, errorCode, now);
    }

    // The alert commits with the failure.
    @Transactional
    public void failed(UUID id, int attempt, String errorCode, Notification alert, Instant now) {
        jdbc.update("""
                UPDATE NOTIFICATIONS SET STATUS = 'FAILED', NEXT_ATTEMPT_AT = NULL WHERE NOTIFICATION_ID = ?
                """, id.toString());
        addAttempt(id, attempt, errorCode, now);
        save(alert, now);
    }

    private void addAttempt(UUID id, int attempt, String errorCode, Instant now) {
        jdbc.update("""
                INSERT INTO NOTIFICATION_ATTEMPTS (NOTIFICATION_ID, ATTEMPT, ATTEMPTED_AT, ERROR_CODE)
                VALUES (?, ?, ?, ?)
                """, id.toString(), attempt, utc(now), errorCode);
    }

    // The attempts are deleted with their notification.
    public int deleteOlderThan(Instant limit) {
        return jdbc.update("DELETE FROM NOTIFICATIONS WHERE CREATED_AT < ?", utc(limit));
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}

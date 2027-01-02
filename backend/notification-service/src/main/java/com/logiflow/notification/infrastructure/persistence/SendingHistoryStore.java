package com.logiflow.notification.infrastructure.persistence;

import com.logiflow.notification.domain.model.Channel;
import com.logiflow.notification.domain.model.NotificationStatus;
import com.logiflow.notification.domain.model.NotificationType;
import com.logiflow.notification.domain.model.RecipientRole;
import com.logiflow.notification.domain.model.SendingHistory;
import com.logiflow.notification.domain.model.SendingHistory.Attempt;
import com.logiflow.notification.domain.repository.HistoryFilter;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class SendingHistoryStore {

    private final JdbcTemplate jdbc;

    SendingHistoryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<SendingHistory> search(HistoryFilter filter) {

        List<Object> arguments = new ArrayList<>();
        String sql = "SELECT * FROM NOTIFICATIONS" + conditions(filter, arguments) + """
                 ORDER BY CREATED_AT DESC, NOTIFICATION_ID
                OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                """;
        arguments.add(filter.offset());
        arguments.add(filter.size());

        return jdbc.query(sql, (row, n) -> map(row), arguments.toArray());
    }

    public long count(HistoryFilter filter) {
        List<Object> arguments = new ArrayList<>();
        String sql = "SELECT COUNT(*) FROM NOTIFICATIONS" + conditions(filter, arguments);
        return jdbc.queryForObject(sql, Long.class, arguments.toArray());
    }

    private static String conditions(HistoryFilter filter, List<Object> arguments) {

        StringBuilder sql = new StringBuilder(" WHERE 1 = 1");

        if (filter.status() != null) {
            sql.append(" AND STATUS = ?");
            arguments.add(filter.status().name());
        }
        if (filter.deliveryId() != null) {
            sql.append(" AND DELIVERY_ID = ?");
            arguments.add(filter.deliveryId().toString());
        }

        return sql.toString();
    }

    private SendingHistory map(ResultSet row) throws SQLException {

        String id = row.getString("NOTIFICATION_ID");
        String delivery = row.getString("DELIVERY_ID");

        return new SendingHistory(UUID.fromString(id),
                NotificationType.valueOf(row.getString("NOTIFICATION_TYPE")),
                RecipientRole.valueOf(row.getString("RECIPIENT_ROLE")),
                Channel.valueOf(row.getString("CHANNEL")),
                delivery == null ? null : UUID.fromString(delivery),
                row.getString("TITLE"), row.getString("BODY"),
                NotificationStatus.valueOf(row.getString("STATUS")),
                instant(row, "CREATED_AT"), instant(row, "SENT_AT"), instant(row, "NEXT_ATTEMPT_AT"),
                attempts(id));
    }

    private List<Attempt> attempts(String notification) {
        return jdbc.query("""
                SELECT ATTEMPT, ATTEMPTED_AT, ERROR_CODE FROM NOTIFICATION_ATTEMPTS
                WHERE NOTIFICATION_ID = ? ORDER BY ATTEMPT
                """, (row, n) -> new Attempt(row.getInt("ATTEMPT"), instant(row, "ATTEMPTED_AT"),
                        row.getString("ERROR_CODE")), notification);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}

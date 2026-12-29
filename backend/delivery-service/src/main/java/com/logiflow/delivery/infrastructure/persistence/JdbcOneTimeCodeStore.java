package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.model.entities.OneTimeCode;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.repository.OneTimeCodeStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
class JdbcOneTimeCodeStore implements OneTimeCodeStore {

    private final JdbcTemplate jdbc;

    JdbcOneTimeCodeStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<OneTimeCode> lock(UUID deliveryId) {
        return jdbc.query("""
                SELECT DELIVERY_ID, PURPOSE, CODE_HASH, SENT_AT, RESEND_COUNT, ERROR_COUNT, CONSUMED_AT
                FROM ONE_TIME_CODES
                WHERE DELIVERY_ID = ?
                ORDER BY PURPOSE
                FOR UPDATE
                """, (row, number) -> new OneTimeCode(
                        UUID.fromString(row.getString("DELIVERY_ID")),
                        CodePurpose.valueOf(row.getString("PURPOSE")),
                        row.getString("CODE_HASH"),
                        instant(row, "SENT_AT"),
                        row.getInt("RESEND_COUNT"),
                        row.getInt("ERROR_COUNT"),
                        instant(row, "CONSUMED_AT")),
                deliveryId.toString());
    }

    @Override
    public void insert(OneTimeCode code) {
        jdbc.update("""
                INSERT INTO ONE_TIME_CODES (
                    CODE_HASH, SENT_AT, RESEND_COUNT, ERROR_COUNT, CONSUMED_AT, DELIVERY_ID, PURPOSE
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """, values(code));
    }

    @Override
    public void update(OneTimeCode code) {
        int updated = jdbc.update("""
                UPDATE ONE_TIME_CODES
                SET CODE_HASH = ?, SENT_AT = ?, RESEND_COUNT = ?, ERROR_COUNT = ?, CONSUMED_AT = ?
                WHERE DELIVERY_ID = ? AND PURPOSE = ?
                """, values(code));

        if (updated != 1) {
            throw new IllegalStateException("Unknown one-time code");
        }
    }

    private static Object[] values(OneTimeCode code) {
        return new Object[]{
                code.hash(), utc(code.sentAt()), code.resends(), code.errors(),
                utc(code.consumedAt()), code.deliveryId().toString(), code.purpose().name()
        };
    }

    private static OffsetDateTime utc(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}

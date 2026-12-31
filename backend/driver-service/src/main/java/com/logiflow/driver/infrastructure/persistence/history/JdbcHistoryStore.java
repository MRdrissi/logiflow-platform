package com.logiflow.driver.infrastructure.persistence.history;

import com.logiflow.driver.domain.model.history.HistoryEntry;
import com.logiflow.driver.domain.model.history.HistoryOutcome;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.repository.history.HistoryFilter;
import com.logiflow.driver.domain.repository.history.HistoryStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcHistoryStore implements HistoryStore {

    // The stops of a removed mission are deleted, so a route is over once every remaining
    // stop is completed.
    private static final String ENTRIES = """
            FROM (
                SELECT
                    'DELIVERY' AS ENTRY_TYPE, m.DELIVERY_ID, m.DELIVERY_REFERENCE AS REFERENCE,
                    CASE
                        WHEN m.STATUS = 'REASSIGNED' AND EXISTS (
                            SELECT 1 FROM TRANSFERS t
                            WHERE t.FROM_MISSION_ID = m.MISSION_ID AND t.RECEIVED_AT IS NOT NULL
                        ) THEN 'TRANSFERRED'
                        ELSE m.STATUS
                    END AS OUTCOME,
                    COALESCE(m.COMPLETED_AT, m.REMOVED_AT) AS ENDED_AT,
                    m.ROUTE_REFERENCE, m.ROUTE_DATE, m.PICKUP_CITY, m.DESTINATION_CITY,
                    CAST(NULL AS NUMBER(10)) AS COMPLETED_STOPS
                FROM (
                    SELECT
                        a.*,
                        ROW_NUMBER() OVER (
                            PARTITION BY a.DELIVERY_ID
                            ORDER BY a.ASSIGNED_AT DESC, a.MISSION_ID
                        ) AS ASSIGNMENT_RANK
                    FROM MISSIONS a
                    WHERE a.DRIVER_ID = ?
                ) m
                WHERE m.ASSIGNMENT_RANK = 1
                  AND m.STATUS IN ('COMPLETED', 'FAILED', 'CANCELLED', 'REASSIGNED')
                UNION ALL
                SELECT
                    'ROUTE', NULL, r.ROUTE_REFERENCE, 'COMPLETED', MAX(s.COMPLETED_AT),
                    r.ROUTE_REFERENCE, r.ROUTE_DATE, NULL, NULL, COUNT(*)
                FROM ROUTES r
                JOIN ROUTE_STOPS s ON s.ROUTE_REFERENCE = r.ROUTE_REFERENCE
                WHERE r.DRIVER_ID = ?
                GROUP BY r.ROUTE_REFERENCE, r.ROUTE_DATE
                HAVING COUNT(*) = COUNT(s.COMPLETED_AT)
            ) h
            WHERE 1 = 1
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcHistoryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<HistoryEntry> search(UUID driverId, HistoryFilter filter) {

        List<Object> arguments = arguments(driverId);
        String sql = "SELECT h.* " + ENTRIES + conditions(filter, arguments) + """
                 ORDER BY h.ENDED_AT DESC, h.ENTRY_TYPE, h.REFERENCE
                OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                """;
        arguments.add(filter.offset());
        arguments.add(filter.size());

        return jdbcTemplate.query(sql, (row, index) -> map(row), arguments.toArray());
    }

    @Override
    public long count(UUID driverId, HistoryFilter filter) {

        List<Object> arguments = arguments(driverId);
        String sql = "SELECT COUNT(*) " + ENTRIES + conditions(filter, arguments);

        return jdbcTemplate.queryForObject(sql, Long.class, arguments.toArray());
    }

    @Override
    public Optional<HistoryEntry> findDelivery(UUID driverId, UUID deliveryId) {
        return jdbcTemplate.query("SELECT h.* " + ENTRIES + " AND h.DELIVERY_ID = ?",
                (row, index) -> map(row), driverId.toString(), driverId.toString(),
                deliveryId.toString()).stream().findFirst();
    }

    private static List<Object> arguments(UUID driverId) {
        return new ArrayList<>(List.of(driverId.toString(), driverId.toString()));
    }

    private static String conditions(HistoryFilter filter, List<Object> arguments) {

        StringBuilder sql = new StringBuilder();

        if (!filter.search().isEmpty()) {
            sql.append(" AND INSTR(LOWER(h.REFERENCE), LOWER(?)) > 0");
            arguments.add(filter.search());
        }
        if (filter.from() != null) {
            sql.append(" AND h.ENDED_AT >= ?");
            arguments.add(startOf(filter.from()));
        }
        if (filter.to() != null) {
            sql.append(" AND h.ENDED_AT < ?");
            arguments.add(startOf(filter.to().plusDays(1)));
        }
        if (filter.outcome() != null) {
            sql.append(" AND h.OUTCOME = ?");
            arguments.add(filter.outcome().name());
        }

        return sql.toString();
    }

    private static OffsetDateTime startOf(LocalDate day) {
        return day.atStartOfDay(DeliveryJob.ROUTE_ZONE).toOffsetDateTime();
    }

    private static HistoryEntry map(ResultSet row) throws SQLException {

        HistoryEntry.Type type = HistoryEntry.Type.valueOf(row.getString("ENTRY_TYPE"));
        String delivery = row.getString("DELIVERY_ID");

        return new HistoryEntry(
                type,
                delivery == null ? null : UUID.fromString(delivery),
                row.getString("REFERENCE"),
                HistoryOutcome.valueOf(row.getString("OUTCOME")),
                row.getObject("ENDED_AT", OffsetDateTime.class).toInstant(),
                new Mission.Route(row.getString("ROUTE_REFERENCE"),
                        row.getDate("ROUTE_DATE").toLocalDate()),
                row.getString("PICKUP_CITY"),
                row.getString("DESTINATION_CITY"),
                type == HistoryEntry.Type.ROUTE ? row.getInt("COMPLETED_STOPS") : null);
    }
}

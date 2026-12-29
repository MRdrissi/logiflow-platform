package com.logiflow.delivery.integration.cqrs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=false", "eureka.client.enabled=false",
        "spring.datasource.password=unused"})
class DeliveryCqrsTest extends DeliveryCqrsContract {
    @Test
    void projectionFailureRollsBackEventReceiptAndQuote() throws Exception {
        String body = order(owner);
        UUID key = UUID.randomUUID();
        jdbc.execute("ALTER TABLE DELIVERY_READ_MODEL ADD CONSTRAINT fail_projection CHECK (1=0)");
        try {
            write(BASE, client, key, body).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
            assertEquals(0, count("DELIVERY_EVENTS", owner));
            assertEquals(0, count("DELIVERY_COMMAND_RECEIPTS", owner));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM DELIVERY_QUOTES WHERE CLIENT_ID=? AND DELIVERY_ID IS NOT NULL",
                    Integer.class, owner));
        } finally {
            jdbc.execute("ALTER TABLE DELIVERY_READ_MODEL DROP CONSTRAINT fail_projection");
        }
        write(BASE, client, key, body).andExpect(status().isCreated());
    }

    @Test
    void migrationRestoresLegacyTimelineAndRejectsIncompleteAssignments() throws Exception {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:upgrade" + UUID.randomUUID() + ";MODE=Oracle", "sa", "");
        try (var connection = source.getConnection()) {
            var legacy = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            Fixture.migrate(legacy, 6, 6);
            String insert = """
                    INSERT INTO DELIVERY_READ_MODEL
                    (DELIVERY_ID, CLIENT_ID, PUBLIC_REFERENCE, PICKUP_JSON, DESTINATION_JSON, PARCEL_JSON,
                     PICKUP_ADDRESS, DESTINATION_ADDRESS, PRICE_MAD, STATUS, AGGREGATE_VERSION,
                     CREATED_AT, UPDATED_AT, CANCEL_REASON)
                    VALUES (?, 'client', ?, '{}', '{}', '{}', 'A', 'B', 35, ?, ?,
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?)
                    """;
            legacy.update(insert, "a", "LF-A", "REQUESTED", 1, null);
            legacy.update(insert, "b", "LF-B", "CANCELLED", 2, "CHANGE_OF_PLANS");
            Fixture.migrate(legacy, 7, 9);
            assertEquals(List.of("DeliveryCreated", "DeliveryCreated", "DeliveryCancelled"),
                    legacy.queryForList("""
                            SELECT EVENT_TYPE FROM DELIVERY_TIMELINE ORDER BY DELIVERY_ID, AGGREGATE_VERSION
                            """, String.class));
            assertThrows(DataIntegrityViolationException.class, () -> legacy.update("""
                            UPDATE DELIVERY_READ_MODEL SET STATUS='SCHEDULED', AGGREGATE_VERSION=2
                            WHERE DELIVERY_ID='a'
                            """));
        }
    }

    // H2 exercises the HTTP, transaction, projection and query paths in regular builds.
    // Native Oracle JSON, deferred FK, loading via Flyway and locking are covered by the IT.
    @TestConfiguration
    static class Fixture {
        @Bean
        DataSource dataSource() throws IOException {
            var source = new DriverManagerDataSource(
                    "jdbc:h2:mem:cqrs;MODE=Oracle;DB_CLOSE_DELAY=-1", "sa", "");
            var jdbc = new JdbcTemplate(source);
            migrate(jdbc, 2, 11);
            return source;
        }

        static void migrate(JdbcTemplate jdbc, int first, int last) throws IOException {
            var files = new PathMatchingResourcePatternResolver();
            for (int version = first; version <= last; version++) {
                var resource = files.getResources("classpath*:db/migration/V" + version + "__*.sql")[0];
                String ddl = resource.getContentAsString(StandardCharsets.UTF_8)
                        .replaceAll("(?m)^--.*$", "")
                        .replace("PAYLOAD JSON", "PAYLOAD CLOB")
                        .replaceAll("(?s),\\s*CONSTRAINT FK_COMMAND_RESULT_EVENT.*?DEFERRED", "")
                        .replaceAll("VARCHAR2\\((\\d+) CHAR\\)", "VARCHAR($1)")
                        .replace("DEFAULT SYSTIMESTAMP", "DEFAULT CURRENT_TIMESTAMP")
                        .replace("NOCYCLE", "NO CYCLE");
                for (String statement : ddl.split(";")) {
                    if (!statement.isBlank()) {
                        jdbc.execute(statement);
                    }
                }
            }
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source) {
                private String adapt(String sql) {
                    return sql.replace("JSON(?)", "?")
                            .replaceAll("(?s)JSON_SERIALIZE\\(.*?RETURNING CLOB\\s*\\)", "PAYLOAD");
                }

                @Override
                public int update(String sql, PreparedStatementSetter setter) {
                    return super.update(adapt(sql), setter);
                }

                @Override
                public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                    return super.query(adapt(sql), mapper, args);
                }

                @Override
                public void query(String sql, RowCallbackHandler handler) {
                    super.query(adapt(sql), handler);
                }

                @Override
                public void execute(String sql) {
                    if (!sql.startsWith("LOCK TABLE ")) {
                        super.execute(sql);
                    }
                }
            };
        }
    }
}

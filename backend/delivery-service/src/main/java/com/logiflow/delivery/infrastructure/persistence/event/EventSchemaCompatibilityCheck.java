package com.logiflow.delivery.infrastructure.persistence.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

// Contract v2 §11: stop when the store holds an event schema this version cannot replay.
@Component
public class EventSchemaCompatibilityCheck
        implements ApplicationRunner {

    private static final String UNSUPPORTED_SCHEMAS = """
            SELECT EVENT_SCHEMA_VERSION, COUNT(*) AS EVENT_COUNT
            FROM DELIVERY_EVENTS
            WHERE EVENT_SCHEMA_VERSION <> ?
            GROUP BY EVENT_SCHEMA_VERSION
            ORDER BY EVENT_SCHEMA_VERSION
            """;

    private final JdbcTemplate jdbcTemplate;

    public EventSchemaCompatibilityCheck(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        verify();
    }

    public void verify() {

        Map<Integer, Long> unsupported = new LinkedHashMap<>();

        jdbcTemplate.query(
                UNSUPPORTED_SCHEMAS,
                resultSet -> {
                    unsupported.put(
                            resultSet.getInt("EVENT_SCHEMA_VERSION"),
                            resultSet.getLong("EVENT_COUNT")
                    );
                },
                EventMetadata.SCHEMA_VERSION
        );

        if (!unsupported.isEmpty()) {
            throw new IllegalStateException(
                    "Unsupported event schemas stored (schema version=event count): "
                            + unsupported
                            + ". Supported schema: " + EventMetadata.SCHEMA_VERSION
            );
        }
    }
}

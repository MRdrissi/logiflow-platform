package com.logiflow.delivery.integration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE
)
@Transactional
class DeliveryEventStoreSchemaIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    private static final String CREATED_PAYLOAD = """
            {
                "clientId": "client-001",
                "pickupAddress": {
                    "street": "Avenue Mohammed V",
                    "city": "Rabat",
                    "postalCode": null,
                    "countryCode": "MA"
                },
                "destinationAddress": {
                    "street": "Avenue Hassan II",
                    "city": "Sale",
                    "postalCode": null,
                    "countryCode": "MA"
                },
                "parcel": {
                    "description": "Documents",
                    "weightKg": 0.5
                },
                "instructions": null
            }
            """;

    private void insertEvent(
            UUID eventId,
            UUID deliveryId,
            int aggregateVersion,
            int eventSchemaVersion,
            String eventType,
            String payload
    ) {

        jdbcTemplate.update(
                """
                INSERT INTO DELIVERY_EVENTS (
                    EVENT_ID,
                    DELIVERY_ID,
                    AGGREGATE_VERSION,
                    EVENT_TYPE,
                    EVENT_SCHEMA_VERSION,
                    PAYLOAD,
                    OCCURRED_AT,
                    ACTOR_ID,
                    COMMAND_ID
                )
                VALUES (
                    ?, ?, ?, ?, ?, JSON(?),
                    SYSTIMESTAMP AT TIME ZONE 'UTC',
                    ?, ?
                )
                """,
                eventId.toString(),
                deliveryId.toString(),
                aggregateVersion,
                eventType,
                eventSchemaVersion,
                payload,
                "client-001",
                UUID.randomUUID().toString()
        );
    }

    private void insertCreatedEvent(
            UUID eventId,
            UUID deliveryId
    ) {

        insertEvent(
                eventId,
                deliveryId,
                1,
                1,
                "DeliveryCreated",
                CREATED_PAYLOAD
        );
    }

    private int countEvents(UUID deliveryId) {

        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM DELIVERY_EVENTS
                WHERE DELIVERY_ID = ?
                """,
                Integer.class,
                deliveryId.toString()
        );

        return count;
    }

    private void assertOracleError(
            int expectedErrorCode,
            DataAccessException exception
    ) {

        SQLException cause = assertInstanceOf(
                SQLException.class,
                exception.getCause()
        );

        assertEquals(
                expectedErrorCode,
                cause.getErrorCode()
        );
    }

    @Test
    void shouldApplyEventStoreMigration() {

        assertTrue(
                Arrays.stream(flyway.info().applied())
                        .anyMatch(migration ->
                                migration.getVersion() != null
                                        && "2".equals(
                                        migration.getVersion().getVersion()
                                )
                                        && migration.getState()
                                        == MigrationState.SUCCESS
                        )
        );

        String payloadType = jdbcTemplate.queryForObject(
                """
                SELECT DATA_TYPE
                FROM USER_TAB_COLUMNS
                WHERE TABLE_NAME = 'DELIVERY_EVENTS'
                  AND COLUMN_NAME = 'PAYLOAD'
                """,
                String.class
        );

        assertEquals("JSON", payloadType);
    }

    @Test
    void shouldStoreMultipleVersionsForSameDelivery() {

        UUID deliveryId = UUID.randomUUID();

        insertCreatedEvent(
                UUID.randomUUID(),
                deliveryId
        );

        insertEvent(
                UUID.randomUUID(),
                deliveryId,
                2,
                1,
                "DeliveryCancelled",
                "{}"
        );

        assertEquals(2, countEvents(deliveryId));

        assertEquals(
                java.util.List.of(1, 2),
                jdbcTemplate.queryForList(
                        """
                        SELECT AGGREGATE_VERSION
                        FROM DELIVERY_EVENTS
                        WHERE DELIVERY_ID = ?
                        ORDER BY AGGREGATE_VERSION ASC
                        """,
                        Integer.class,
                        deliveryId.toString()
                )
        );

        String clientId = jdbcTemplate.queryForObject(
                """
                SELECT JSON_VALUE(PAYLOAD, '$.clientId')
                FROM DELIVERY_EVENTS
                WHERE DELIVERY_ID = ?
                  AND AGGREGATE_VERSION = 1
                """,
                String.class,
                deliveryId.toString()
        );

        assertEquals("client-001", clientId);
    }

    @Test
    void shouldAllowSameVersionForDifferentDeliveries() {

        UUID firstDeliveryId = UUID.randomUUID();
        UUID secondDeliveryId = UUID.randomUUID();

        insertCreatedEvent(
                UUID.randomUUID(),
                firstDeliveryId
        );

        insertCreatedEvent(
                UUID.randomUUID(),
                secondDeliveryId
        );

        assertEquals(1, countEvents(firstDeliveryId));
        assertEquals(1, countEvents(secondDeliveryId));
    }

    @Test
    void shouldRejectDuplicateEventId() {

        UUID eventId = UUID.randomUUID();

        insertCreatedEvent(
                eventId,
                UUID.randomUUID()
        );

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                () -> insertCreatedEvent(
                        eventId,
                        UUID.randomUUID()
                )
        );

        assertOracleError(1, exception);
    }

    @Test
    void shouldRejectDuplicateAggregateVersion() {

        UUID deliveryId = UUID.randomUUID();

        insertCreatedEvent(
                UUID.randomUUID(),
                deliveryId
        );

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                () -> insertCreatedEvent(
                        UUID.randomUUID(),
                        deliveryId
                )
        );

        assertOracleError(1, exception);

        assertEquals(1, countEvents(deliveryId));
    }

    @Test
    void shouldRejectInvalidVersions() {

        DataAccessException aggregateException = assertThrows(
                DataAccessException.class,
                () -> insertEvent(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        0,
                        1,
                        "DeliveryCreated",
                        CREATED_PAYLOAD
                )
        );

        assertOracleError(2290, aggregateException);

        DataAccessException schemaException = assertThrows(
                DataAccessException.class,
                () -> insertEvent(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        1,
                        0,
                        "DeliveryCreated",
                        CREATED_PAYLOAD
                )
        );

        assertOracleError(2290, schemaException);
    }

    @Test
    void shouldRejectInvalidJsonPayload() {

        UUID deliveryId = UUID.randomUUID();

        assertThrows(
                DataAccessException.class,
                () -> insertEvent(
                        UUID.randomUUID(),
                        deliveryId,
                        1,
                        1,
                        "DeliveryCreated",
                        "{"
                )
        );

        assertEquals(0, countEvents(deliveryId));
    }
}
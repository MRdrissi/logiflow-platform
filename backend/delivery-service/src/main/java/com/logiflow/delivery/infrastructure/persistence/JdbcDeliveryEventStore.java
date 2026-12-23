package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.EventMetadata;
import com.logiflow.delivery.domain.exception.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.exception.UnsupportedEventSchemaException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcDeliveryEventStore
        implements DeliveryEventStore {

    private static final String INSERT_EVENT = """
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
            VALUES (?, ?, ?, ?, ?, JSON(?), ?, ?, ?)
            """;

    private static final String SELECT_EVENTS = """
            SELECT
                EVENT_ID,
                DELIVERY_ID,
                AGGREGATE_VERSION,
                EVENT_TYPE,
                EVENT_SCHEMA_VERSION,
                JSON_SERIALIZE(
                    PAYLOAD RETURNING CLOB
                ) AS PAYLOAD_JSON,
                OCCURRED_AT,
                ACTOR_ID,
                COMMAND_ID
            FROM DELIVERY_EVENTS
            WHERE DELIVERY_ID = ?
            """;

    private static final String SELECT_ORDERED_EVENTS =
            SELECT_EVENTS + """
                ORDER BY AGGREGATE_VERSION ASC
                """;

    private static final String SELECT_EVENTS_THROUGH_VERSION =
            SELECT_EVENTS + """
                AND AGGREGATE_VERSION <= ?
                ORDER BY AGGREGATE_VERSION ASC
                """;

    private final JdbcTemplate jdbcTemplate;
    private final DeliveryEventSerializer serializer;

    public JdbcDeliveryEventStore(
            JdbcTemplate jdbcTemplate,
            DeliveryEventSerializer serializer
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.serializer = serializer;
    }

    // ==================================================
    // APPEND
    // ==================================================

    @Override
    @Transactional
    public void append(DeliveryEvent event) {

        Objects.requireNonNull(event, "event");

        EventMetadata metadata = event.metadata();

        List<DeliveryEvent> history = new ArrayList<>(
                loadEvents(metadata.deliveryId())
        );

        int currentVersion = history.isEmpty()
                ? 0
                : history.get(history.size() - 1)
                .metadata()
                .aggregateVersion();

        int expectedVersion =
                metadata.aggregateVersion() - 1;

        if (expectedVersion != currentVersion) {
            throw new DeliveryVersionConflictException(
                    expectedVersion,
                    currentVersion
            );
        }

        // Validate the complete history before persisting.
        history.add(event);

        Delivery.rehydrate(history);

        String payload = serializer.serialize(event);

        try {

            jdbcTemplate.update(
                    INSERT_EVENT,
                    statement -> {

                        statement.setString(
                                1, metadata.eventId().toString()
                        );

                        statement.setString(
                                2, metadata.deliveryId().toString()
                        );

                        statement.setInt(
                                3, metadata.aggregateVersion()
                        );

                        statement.setString(
                                4, event.eventType()
                        );

                        statement.setInt(
                                5, metadata.eventSchemaVersion()
                        );

                        statement.setString(6, payload);

                        statement.setObject(
                                7,
                                metadata.occurredAt()
                                        .atOffset(ZoneOffset.UTC),
                                Types.TIMESTAMP_WITH_TIMEZONE
                        );

                        statement.setString(
                                8, metadata.actorId()
                        );

                        statement.setString(
                                9, metadata.commandId().toString()
                        );
                    }
            );

        } catch (DuplicateKeyException exception) {

            int actualVersion = load(metadata.deliveryId())
                    .map(Delivery::version)
                    .orElse(0);

            if (actualVersion != expectedVersion) {

                throw new DeliveryVersionConflictException(
                        expectedVersion,
                        actualVersion
                );
            }

            throw exception;
        }
    }

    // ==================================================
    // LOAD EVENTS
    // ==================================================

    @Override
    public List<DeliveryEvent> loadEvents(UUID deliveryId) {

        Objects.requireNonNull(deliveryId, "deliveryId");

        return List.copyOf(
                jdbcTemplate.query(
                        SELECT_ORDERED_EVENTS,
                        this::mapEvent,
                        deliveryId.toString()
                )
        );
    }

    @Override
    public List<DeliveryEvent> loadEventsThroughVersion(
            UUID deliveryId,
            int version
    ) {

        Objects.requireNonNull(deliveryId, "deliveryId");

        if (version < 1) {
            throw new IllegalArgumentException(
                    "Version must be strictly positive"
            );
        }

        return List.copyOf(
                jdbcTemplate.query(
                        SELECT_EVENTS_THROUGH_VERSION,
                        this::mapEvent,
                        deliveryId.toString(),
                        version
                )
        );
    }

    // ==================================================
    // ROW MAPPING
    // ==================================================

    private DeliveryEvent mapEvent(
            ResultSet resultSet,
            int rowNumber
    ) throws SQLException {

        UUID eventId = UUID.fromString(
                resultSet.getString("EVENT_ID")
        );

        int schemaVersion =
                resultSet.getInt("EVENT_SCHEMA_VERSION");

        // Contract v2 §5: reject the schema before interpreting the payload.
        if (schemaVersion != EventMetadata.SCHEMA_VERSION) {
            throw new UnsupportedEventSchemaException(
                    eventId,
                    schemaVersion
            );
        }

        EventMetadata metadata = new EventMetadata(

                eventId,

                UUID.fromString(
                        resultSet.getString("DELIVERY_ID")
                ),

                resultSet.getInt("AGGREGATE_VERSION"),

                schemaVersion,

                resultSet.getObject(
                        "OCCURRED_AT",
                        OffsetDateTime.class
                ).toInstant(),

                resultSet.getString("ACTOR_ID"),

                UUID.fromString(
                        resultSet.getString("COMMAND_ID")
                )
        );

        String eventType =
                resultSet.getString("EVENT_TYPE");

        String payload =
                resultSet.getString("PAYLOAD_JSON");

        return serializer.deserialize(
                eventType,
                metadata,
                payload
        );
    }
}
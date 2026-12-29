package com.logiflow.delivery.integration.eventstore;

import com.logiflow.delivery.application.command.CancelDeliveryHandler;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.exception.event.UnsupportedEventSchemaException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;
import com.logiflow.delivery.infrastructure.persistence.event.DeliveryEventSerializer;
import com.logiflow.delivery.infrastructure.persistence.event.EventSchemaCompatibilityCheck;
import com.logiflow.delivery.infrastructure.persistence.event.JdbcDeliveryEventStore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Stored histories written by older or intermediate versions are detected and
 * rejected without being rewritten. Valid histories replay deterministically.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class DeliveryEventCompatibilityIT {

    private static final String CLIENT_ID =
            "915fdde0-75ed-41d3-8884-bc9fa540312e";

    private static final Instant CREATED_AT =
            Instant.parse("2027-01-10T12:00:00Z");

    private static final Instant CANCELLED_AT =
            Instant.parse("2027-01-10T12:15:00Z");

    // Contract v2 §6.2 creation data, with members in another order
    // and the price written as 35 instead of 35.00.
    private static final String CONTRACT_CREATED_PAYLOAD = """
            {
              "price": {"currency": "MAD", "amount": 35},
              "quoteId": "09cb28f9-56af-4847-9286-21450964b61a",
              "clientId": "915fdde0-75ed-41d3-8884-bc9fa540312e",
              "reference": "LF-20270110-0042",
              "parcel": {
                "heightCm": 2, "widthCm": 24, "lengthCm": 32, "weightKg": 0.5,
                "fragile": false, "description": "Signed documents", "category": "DOCUMENTS"
              },
              "destination": {
                "instructions": null,
                "timeWindow": {"endAt": "2099-01-11T11:15:00Z", "startAt": "2099-01-11T10:45:00Z"},
                "address": {"longitude": -6.807, "latitude": 34.038, "countryCode": "MA",
                            "postalCode": "11000", "city": "Salé", "street": "Avenue Hassan II"},
                "contact": {"phoneNumber": "+212600000002", "fullName": "Sami Test"}
              },
              "pickup": {
                "instructions": "Call before arrival",
                "timeWindow": {"endAt": "2099-01-11T10:15:00Z", "startAt": "2099-01-11T09:45:00Z"},
                "address": {"longitude": -6.835, "latitude": 34.016, "countryCode": "MA",
                            "postalCode": "10000", "city": "Rabat", "street": "Avenue Mohammed V"},
                "contact": {"phoneNumber": "+212600000001", "fullName": "Amal Test"}
              }
            }
            """;

    // Contract v1 §5 creation payload (schema 1).
    private static final String SCHEMA_1_CREATED_PAYLOAD = """
            {
              "clientId": "915fdde0-75ed-41d3-8884-bc9fa540312e",
              "pickupAddress": {"street": "Avenue Mohammed V", "city": "Rabat", "countryCode": "MA"},
              "destinationAddress": {"street": "Avenue Hassan II", "city": "Salé", "countryCode": "MA"},
              "parcel": {"weightKg": 0.5},
              "instructions": "Call before arrival"
            }
            """;

    // Schema 2 shape written before ST-02-02-09: no reference, quote or price.
    private static final String INTERMEDIATE_CREATED_PAYLOAD =
            CONTRACT_CREATED_PAYLOAD
                    .replace("\"price\": {\"currency\": \"MAD\", \"amount\": 35},", "")
                    .replace("\"quoteId\": \"09cb28f9-56af-4847-9286-21450964b61a\",", "")
                    .replace("\"reference\": \"LF-20270110-0042\",", "");

    private static final String CANCELLED_PAYLOAD = """
            {"comment": "The recipient is unavailable.", "reason": "OTHER"}
            """;

    @Autowired
    private DeliveryEventStore eventStore;

    @Autowired
    private DeliveryEventPublisher publisher;

    @Autowired
    private CancelDeliveryHandler cancelHandler;

    @Autowired
    private EventSchemaCompatibilityCheck compatibilityCheck;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    // ==================================================
    // HELPERS
    // ==================================================

    private void insertEvent(
            UUID deliveryId,
            int aggregateVersion,
            int schemaVersion,
            String eventType,
            String payload,
            Instant occurredAt
    ) {

        jdbcTemplate.update(
                """
                INSERT INTO DELIVERY_EVENTS (
                    EVENT_ID, DELIVERY_ID, AGGREGATE_VERSION, EVENT_TYPE,
                    EVENT_SCHEMA_VERSION, PAYLOAD, OCCURRED_AT, ACTOR_ID, COMMAND_ID
                )
                VALUES (
                    ?, ?, ?, ?, ?, JSON(?),
                    FROM_TZ(TO_TIMESTAMP(?, 'YYYY-MM-DD"T"HH24:MI:SS"Z"'), 'UTC'),
                    ?, ?
                )
                """,
                UUID.randomUUID().toString(),
                deliveryId.toString(),
                aggregateVersion,
                eventType,
                schemaVersion,
                payload,
                occurredAt.toString(),
                CLIENT_ID,
                UUID.randomUUID().toString()
        );
    }

    private void insertCreated(UUID deliveryId, int schemaVersion, String payload) {
        insertEvent(deliveryId, 1, schemaVersion, "DeliveryCreated", payload, CREATED_AT);
    }

    private void insertCancelled(UUID deliveryId, int schemaVersion, String payload) {
        insertEvent(deliveryId, 2, schemaVersion, "DeliveryCancelled", payload, CANCELLED_AT);
    }

    // One fingerprint per stored row: any rewrite of any column changes it.
    private List<String> storedRows(UUID deliveryId) {

        return jdbcTemplate.queryForList(
                """
                SELECT RAWTOHEX(STANDARD_HASH(
                           EVENT_ID || '|' || AGGREGATE_VERSION || '|' || EVENT_TYPE || '|'
                           || EVENT_SCHEMA_VERSION || '|'
                           || JSON_SERIALIZE(PAYLOAD RETURNING VARCHAR2(4000)) || '|'
                           || TO_CHAR(OCCURRED_AT, 'YYYY-MM-DD"T"HH24:MI:SS.FF9TZR') || '|'
                           || ACTOR_ID || '|' || COMMAND_ID,
                           'SHA256'))
                FROM DELIVERY_EVENTS
                WHERE DELIVERY_ID = ?
                ORDER BY AGGREGATE_VERSION
                """,
                String.class,
                deliveryId.toString()
        );
    }

    private int countReceipts(UUID deliveryId) {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM DELIVERY_COMMAND_RECEIPTS WHERE DELIVERY_ID = ?",
                Integer.class,
                deliveryId.toString()
        );
    }

    // Every replayed field, so two replays can be compared with equals.
    private record Snapshot(
            UUID id, String clientId, String reference,
            DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel,
            UUID quoteId, Money price, DeliveryStatus status,
            CancellationDetails cancellation, int version,
            Instant createdAt, Instant updatedAt
    ) {
        static Snapshot of(Delivery delivery) {
            return new Snapshot(
                    delivery.id(), delivery.clientId(), delivery.reference(),
                    delivery.pickup(), delivery.destination(), delivery.parcel(),
                    delivery.quoteId(), delivery.price(), delivery.status(),
                    delivery.cancellation(), delivery.version(),
                    delivery.createdAt(), delivery.updatedAt()
            );
        }
    }

    // ==================================================
    // UNSUPPORTED SCHEMAS
    // ==================================================

    @Test
    void shouldRejectSchema1HistoryWithoutRewritingIt() {

        UUID deliveryId = UUID.randomUUID();
        insertCreated(deliveryId, 1, SCHEMA_1_CREATED_PAYLOAD);
        List<String> before = storedRows(deliveryId);

        UnsupportedEventSchemaException exception = assertThrows(
                UnsupportedEventSchemaException.class,
                () -> eventStore.load(deliveryId)
        );

        assertEquals(1, exception.schemaVersion());
        assertEquals(before, storedRows(deliveryId));
    }

    @Test
    void shouldRejectFutureSchemaWithoutRewritingIt() {

        UUID deliveryId = UUID.randomUUID();
        insertCreated(deliveryId, 3, CONTRACT_CREATED_PAYLOAD);
        List<String> before = storedRows(deliveryId);

        UnsupportedEventSchemaException exception = assertThrows(
                UnsupportedEventSchemaException.class,
                () -> eventStore.loadEvents(deliveryId)
        );

        assertEquals(3, exception.schemaVersion());
        assertEquals(before, storedRows(deliveryId));
    }

    @Test
    void shouldRejectIntermediateSchema2PayloadsWithoutRewritingThem() {

        UUID creationOnly = UUID.randomUUID();
        insertCreated(creationOnly, 2, INTERMEDIATE_CREATED_PAYLOAD);

        UUID emptyCancellation = UUID.randomUUID();
        insertCreated(emptyCancellation, 2, CONTRACT_CREATED_PAYLOAD);
        insertCancelled(emptyCancellation, 2, "{}");

        List<String> creationRows = storedRows(creationOnly);
        List<String> cancellationRows = storedRows(emptyCancellation);

        assertThrows(IllegalArgumentException.class, () -> eventStore.load(creationOnly));
        assertThrows(IllegalArgumentException.class, () -> eventStore.load(emptyCancellation));

        assertEquals(creationRows, storedRows(creationOnly));
        assertEquals(cancellationRows, storedRows(emptyCancellation));
    }

    // ==================================================
    // MIXED HISTORIES
    // ==================================================

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldRejectMixedHistoryEntirelyAndIsolateOtherDeliveries() {

        UUID mixed = UUID.randomUUID();
        UUID valid = UUID.randomUUID();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try {
            transaction.executeWithoutResult(status -> {
                insertCreated(mixed, 2, CONTRACT_CREATED_PAYLOAD);
                insertCancelled(mixed, 1, "{}");
                insertCreated(valid, 2, CONTRACT_CREATED_PAYLOAD);
            });

            List<String> before = storedRows(mixed);

            // No partial state: the valid creation alone is never returned.
            assertThrows(UnsupportedEventSchemaException.class, () -> eventStore.load(mixed));

            // A new command on that history fails before writing anything.
            CancelDelivery command = new CancelDelivery(
                    UUID.randomUUID(), mixed, CLIENT_ID, 2, CANCELLATION);

            assertThrows(UnsupportedEventSchemaException.class, () -> cancelHandler.handle(command));

            assertEquals(before, storedRows(mixed));
            assertEquals(0, countReceipts(mixed));

            // Other histories remain readable.
            assertEquals(DeliveryStatus.REQUESTED, eventStore.load(valid).orElseThrow().status());

        } finally {
            transaction.executeWithoutResult(status -> jdbcTemplate.update(
                    "DELETE FROM DELIVERY_EVENTS WHERE DELIVERY_ID IN (?, ?)",
                    mixed.toString(), valid.toString()));
        }
    }

    @Test
    void shouldExtendStoredContractHistoryWithoutRewritingIt() {

        UUID deliveryId = UUID.randomUUID();
        insertCreated(deliveryId, 2, CONTRACT_CREATED_PAYLOAD);
        String storedCreation = storedRows(deliveryId).get(0);

        Delivery cancelled = cancelHandler.handle(new CancelDelivery(
                UUID.randomUUID(), deliveryId, CLIENT_ID, 1, CANCELLATION)).delivery();

        Delivery replayed = eventStore.load(deliveryId).orElseThrow();

        assertEquals(Snapshot.of(cancelled), Snapshot.of(replayed));
        assertEquals(DeliveryStatus.CANCELLED, replayed.status());
        assertEquals("LF-20270110-0042", replayed.reference());
        assertEquals(QUOTE_ID, replayed.quoteId());
        assertEquals(Money.mad(new BigDecimal("35.00")), replayed.price());
        assertEquals(CANCELLATION, replayed.cancellation());
        assertEquals(CREATED_AT, replayed.createdAt());

        List<String> rows = storedRows(deliveryId);
        assertEquals(2, rows.size());
        assertEquals(storedCreation, rows.get(0));
    }

    // ==================================================
    // DETERMINISTIC REPLAY
    // ==================================================

    @Test
    void shouldReplayIdenticallyAcrossReadsAndFreshStoreInstances() {

        UUID deliveryId = UUID.randomUUID();
        insertCreated(deliveryId, 2, CONTRACT_CREATED_PAYLOAD);
        insertCancelled(deliveryId, 2, CANCELLED_PAYLOAD);
        List<String> before = storedRows(deliveryId);

        Snapshot first = Snapshot.of(eventStore.load(deliveryId).orElseThrow());

        // A new store and serializer share no state with the first one, as after a restart.
        DeliveryEventStore restarted = new JdbcDeliveryEventStore(
                jdbcTemplate, new DeliveryEventSerializer(), publisher);

        for (int i = 0; i < 5; i++) {
            assertEquals(first, Snapshot.of(eventStore.load(deliveryId).orElseThrow()));
            assertEquals(first, Snapshot.of(restarted.load(deliveryId).orElseThrow()));
        }

        assertEquals(DeliveryStatus.CANCELLED, first.status());
        assertEquals(CREATED_AT, first.createdAt());
        assertEquals(CANCELLED_AT, first.updatedAt());
        assertEquals(before, storedRows(deliveryId));
    }

    @Test
    void shouldReplayInVersionOrderWhateverThePhysicalInsertionOrder() {

        UUID ordered = UUID.randomUUID();
        insertCreated(ordered, 2, CONTRACT_CREATED_PAYLOAD);
        insertCancelled(ordered, 2, CANCELLED_PAYLOAD);

        UUID reversed = UUID.randomUUID();
        insertCancelled(reversed, 2, CANCELLED_PAYLOAD);
        insertCreated(reversed, 2, CONTRACT_CREATED_PAYLOAD);

        Snapshot expected = Snapshot.of(eventStore.load(ordered).orElseThrow());
        Snapshot actual = Snapshot.of(eventStore.load(reversed).orElseThrow());

        assertEquals(
                new Snapshot(reversed, expected.clientId(), expected.reference(),
                        expected.pickup(), expected.destination(), expected.parcel(),
                        expected.quoteId(), expected.price(), expected.status(),
                        expected.cancellation(), expected.version(),
                        expected.createdAt(), expected.updatedAt()),
                actual
        );
    }

    // ==================================================
    // DEPLOYMENT CHECK (contract v2 §11)
    // ==================================================

    @Test
    void shouldPassCompatibilityCheckForSupportedSchemas() {

        insertCreated(UUID.randomUUID(), 2, CONTRACT_CREATED_PAYLOAD);

        assertDoesNotThrow(() -> compatibilityCheck.verify());
    }

    @Test
    void shouldFailCompatibilityCheckWhenUnsupportedSchemasAreStored() {

        insertCreated(UUID.randomUUID(), 1, SCHEMA_1_CREATED_PAYLOAD);
        insertCreated(UUID.randomUUID(), 1, SCHEMA_1_CREATED_PAYLOAD);
        insertCreated(UUID.randomUUID(), 3, CONTRACT_CREATED_PAYLOAD);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> compatibilityCheck.verify()
        );

        assertTrue(exception.getMessage().contains("{1=2, 3=1}"), exception.getMessage());
    }
}

package com.logiflow.delivery.integration.messaging;

import com.logiflow.delivery.application.command.CancelDeliveryHandler;
import com.logiflow.delivery.application.command.CommandResult;
import com.logiflow.delivery.application.command.CreateDeliveryHandler;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.metadata.EventMetadata;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

// Reads the queue as LOGIFLOW_DRIVER: the Delivery Service cannot read its own queue.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class DeliveryPublicationIT {

    private static final int NO_MESSAGE = 25228;
    private static final String QUEUE = "LOGIFLOW_MESSAGING.DELIVERY_EVENTS_Q";
    private static final String EXCEPTION_QUEUE = "LOGIFLOW_MESSAGING.DELIVERY_EVENTS_EQ";

    // Above the retry limit of the queue: the loop must end before.
    private static final int MAX_ATTEMPTS = 20;

    // Oracle may move the rejected message after the last rollback, not during it.
    private static final Duration MOVE_TIMEOUT = Duration.ofSeconds(60);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CreateDeliveryHandler createHandler;

    @Autowired
    private CancelDeliveryHandler cancelHandler;

    @Autowired
    private DeliveryQuoteStore quoteStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private DeliveryEventPublisher publisher;

    @Value("${spring.datasource.url}")
    private String jdbcUrl;

    @Value("${ORACLE_DRIVER_PASSWORD}")
    private String driverPassword;

    private Connection driver;
    private String actorId;
    private List<byte[]> initialMessages;

    private record QueuedMessage(byte[] queueMessageId, JsonNode content) {
    }

    @BeforeEach
    void setup() throws SQLException {

        actorId = UUID.randomUUID().toString();
        driver = DriverManager.getConnection(
                jdbcUrl, "LOGIFLOW_DRIVER", driverPassword);
        driver.setAutoCommit(false);
        initialMessages = browse(QUEUE).stream()
                .map(QueuedMessage::queueMessageId)
                .toList();
    }

    @AfterEach
    void cleanup() throws SQLException {

        try (Connection connection = driver) {
            for (QueuedMessage message : newMessages()) {
                remove(QUEUE, message.queueMessageId(), "DRIVER_SERVICE");
                // Its copy would become a notification on the local platform.
                remove(QUEUE, message.queueMessageId(), "NOTIFICATION_SERVICE");
            }
            connection.commit();
        } finally {
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_COMMAND_RECEIPTS WHERE ACTOR_ID = ?", actorId);
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_READ_MODEL WHERE CLIENT_ID = ?", actorId);
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_EVENTS WHERE ACTOR_ID = ?", actorId);
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_QUOTES WHERE CLIENT_ID = ?", actorId);
        }
    }

    @Test
    void shouldPublishOneMessagePerCommittedEvent() throws SQLException {

        CommandResult created = createHandler.handle(newCreateCommand());
        CommandResult cancelled = cancelHandler.handle(new CancelDelivery(
                UUID.randomUUID(), created.delivery().id(), actorId, 1, CANCELLATION));

        List<JsonNode> messages = newMessages().stream()
                .map(QueuedMessage::content)
                .sorted(Comparator.comparingInt(
                        message -> message.at("/aggregate/version").asInt()))
                .toList();

        assertEquals(2, messages.size());
        assertPublished(created, messages.get(0));
        assertPublished(cancelled, messages.get(1));
    }

    // Fails if the publisher does not name the exception queue of its messages.
    @Test
    void shouldReachExceptionQueueWhenRejected() throws Exception {

        String messageId = createHandler.handle(newCreateCommand())
                .newEvent().orElseThrow().metadata().eventId().toString();

        int attempts = 0;

        while (reject(messageId)) {
            attempts++;
            assertTrue(attempts < MAX_ATTEMPTS, "The message is retried without limit");
        }

        List<QueuedMessage> rejected = awaitExceptionQueue(messageId);

        for (QueuedMessage message : rejected) {
            remove(EXCEPTION_QUEUE, message.queueMessageId(), "DRIVER_SERVICE");
        }
        driver.commit();

        assertTrue(attempts > 1, "The message was not retried");
        assertEquals(1, rejected.size());
    }

    @Test
    void shouldPublishNothingAfterRollback() throws SQLException {

        CreateDelivery command = newCreateCommand();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            createHandler.handle(command);
            status.setRollbackOnly();
        });

        assertEquals(0, count("DELIVERY_EVENTS", "ACTOR_ID"));
        assertEquals(0, newMessages().size());
    }

    @Test
    void shouldNotPublishAgainForIdenticalRetry() throws SQLException {

        CreateDelivery command = newCreateCommand();

        assertFalse(createHandler.handle(command).replayed());
        assertTrue(createHandler.handle(command).replayed());

        assertEquals(1, newMessages().size());
    }

    @Test
    void shouldRollBackEventAndProjectionWhenEnqueueFails() throws SQLException {

        CreateDelivery command = newCreateCommand();

        doThrow(new DataAccessResourceFailureException("Queue unavailable"))
                .when(publisher).publish(any());

        assertThrows(
                DataAccessResourceFailureException.class,
                () -> createHandler.handle(command)
        );

        assertEquals(0, count("DELIVERY_EVENTS", "ACTOR_ID"));
        assertEquals(0, count("DELIVERY_READ_MODEL", "CLIENT_ID"));
        assertEquals(0, count("DELIVERY_COMMAND_RECEIPTS", "ACTOR_ID"));
        assertEquals(0, newMessages().size());
    }

    private CreateDelivery newCreateCommand() {

        return withQuote(quoteStore, createCommand(
                UUID.randomUUID(), actorId, PICKUP, DESTINATION, PARCEL));
    }

    private void assertPublished(CommandResult result, JsonNode message) {

        EventMetadata metadata = result.newEvent().orElseThrow().metadata();

        assertEquals(metadata.eventId().toString(), message.get("messageId").asString());
        assertEquals(result.newEvent().orElseThrow().eventType(), message.get("type").asString());
        assertEquals(metadata.deliveryId().toString(), message.at("/aggregate/id").asString());
        assertEquals(metadata.aggregateVersion(), message.at("/aggregate/version").asInt());
        assertEquals(metadata.commandId().toString(), message.get("correlationId").asString());
    }

    private int count(String table, String ownerColumn) {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + ownerColumn + " = ?",
                Integer.class,
                actorId
        );
    }

    // Messages already waiting in a local queue are neither counted nor removed.
    private List<QueuedMessage> newMessages() throws SQLException {

        return browse(QUEUE).stream()
                .filter(message -> initialMessages.stream().noneMatch(
                        initial -> Arrays.equals(initial, message.queueMessageId())))
                .toList();
    }

    private List<QueuedMessage> awaitExceptionQueue(String messageId) throws Exception {

        Instant deadline = Instant.now().plus(MOVE_TIMEOUT);

        while (true) {
            List<QueuedMessage> found = browse(EXCEPTION_QUEUE).stream()
                    .filter(message -> messageId.equals(
                            message.content().path("messageId").asString("")))
                    .toList();

            if (!found.isEmpty() || Instant.now().isAfter(deadline)) {
                return found;
            }

            Thread.sleep(1000);
        }
    }

    // Receives the message, then rolls back. Returns false once Oracle stops delivering it.
    private boolean reject(String messageId) throws SQLException {

        try (CallableStatement statement = driver.prepareCall("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    content JSON;
                BEGIN
                    options.consumer_name := 'DRIVER_SERVICE';
                    options.navigation := DBMS_AQ.FIRST_MESSAGE;
                    options.correlation := ?;
                    options.wait := 1;
                    DBMS_AQ.DEQUEUE(
                        queue_name => 'LOGIFLOW_MESSAGING.DELIVERY_EVENTS_Q',
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => queue_message_id
                    );
                END;
                """)) {

            statement.setString(1, messageId);
            statement.execute();
            return true;
        } catch (SQLException exception) {
            if (exception.getErrorCode() != NO_MESSAGE) {
                throw exception;
            }
            return false;
        } finally {
            driver.rollback();
        }
    }

    private List<QueuedMessage> browse(String queue) throws SQLException {

        List<QueuedMessage> messages = new ArrayList<>();

        try (CallableStatement statement = driver.prepareCall("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    content JSON;
                    text CLOB;
                BEGIN
                    options.consumer_name := 'DRIVER_SERVICE';
                    options.dequeue_mode := DBMS_AQ.BROWSE;
                    options.wait := DBMS_AQ.NO_WAIT;
                    options.navigation := CASE ? WHEN 1 THEN DBMS_AQ.FIRST_MESSAGE
                                                 ELSE DBMS_AQ.NEXT_MESSAGE END;
                    DBMS_AQ.DEQUEUE(
                        queue_name => ?,
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => queue_message_id
                    );
                    SELECT JSON_SERIALIZE(content RETURNING CLOB) INTO text FROM dual;
                    ? := queue_message_id;
                    ? := text;
                END;
                """)) {

            statement.setString(2, queue);
            statement.registerOutParameter(3, Types.VARBINARY);
            statement.registerOutParameter(4, Types.CLOB);

            while (true) {
                statement.setInt(1, messages.isEmpty() ? 1 : 0);
                statement.execute();
                messages.add(new QueuedMessage(
                        statement.getBytes(3),
                        JSON.readTree(statement.getString(4))
                ));
            }
        } catch (SQLException exception) {
            if (exception.getErrorCode() != NO_MESSAGE) {
                throw exception;
            }
            return messages;
        } finally {
            driver.rollback();
        }
    }

    private void remove(String queue, byte[] queueMessageId, String subscriber) throws SQLException {

        try (CallableStatement statement = driver.prepareCall("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    content JSON;
                BEGIN
                    options.consumer_name := ?;
                    options.wait := DBMS_AQ.NO_WAIT;
                    options.msgid := ?;
                    DBMS_AQ.DEQUEUE(
                        queue_name => ?,
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => queue_message_id
                    );
                END;
                """)) {

            statement.setString(1, subscriber);
            statement.setBytes(2, queueMessageId);
            statement.setString(3, queue);
            statement.execute();
        }
    }
}

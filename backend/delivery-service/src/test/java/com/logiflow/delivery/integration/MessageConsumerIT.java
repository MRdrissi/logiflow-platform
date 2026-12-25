package com.logiflow.delivery.integration;

import com.logiflow.delivery.infrastructure.messaging.MessageConsumer;
import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;
import com.logiflow.delivery.infrastructure.messaging.MessageHandler;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.CallableStatementCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

// Publishes as LOGIFLOW_DRIVER and consumes as the Delivery Service.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class MessageConsumerIT {

    private static final int WAIT_SECONDS = 1;

    // Above the retry limit of the queue: the loop must end before.
    private static final int MAX_ATTEMPTS = 20;

    // Oracle may move the rejected message after the last rollback, not during it.
    private static final Duration MOVE_TIMEOUT = Duration.ofSeconds(60);

    @Autowired
    private MessageConsumer consumer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${spring.datasource.url}")
    private String jdbcUrl;

    @Value("${ORACLE_DRIVER_PASSWORD}")
    private String driverPassword;

    private final UUID messageId = UUID.randomUUID();
    private final RecordingHandler handler = new RecordingHandler();

    private static class RecordingHandler implements MessageHandler {

        private final List<UUID> handled = new ArrayList<>();
        private int failuresLeft;

        @Override
        public String queue() {
            return "LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q";
        }

        @Override
        public String subscriber() {
            return "DELIVERY_SERVICE";
        }

        @Override
        public void handle(MessageEnvelope message) {

            if (failuresLeft > 0) {
                failuresLeft--;
                throw new IllegalStateException("Forced failure");
            }

            handled.add(message.messageId());
        }
    }

    @AfterEach
    void cleanup() {

        jdbcTemplate.update(
                "DELETE FROM PROCESSED_MESSAGES WHERE MESSAGE_ID = ?", messageId.toString());
    }

    @Test
    void shouldApplyDuplicateMessageOnce() throws SQLException {

        publish(message());
        publish(message());

        assertTrue(consumer.consumeNext(handler, WAIT_SECONDS));
        assertTrue(consumer.consumeNext(handler, WAIT_SECONDS));
        assertFalse(consumer.consumeNext(handler, WAIT_SECONDS));

        assertEquals(List.of(messageId), handler.handled);
        assertEquals(1, countProcessed());
    }

    @Test
    void shouldRetryAfterFailure() throws SQLException {

        publish(message());
        handler.failuresLeft = 1;

        assertThrows(
                IllegalStateException.class,
                () -> consumer.consumeNext(handler, WAIT_SECONDS)
        );
        assertEquals(0, countProcessed());

        assertTrue(consumer.consumeNext(handler, WAIT_SECONDS));

        assertEquals(List.of(messageId), handler.handled);
        assertEquals(1, countProcessed());
    }

    @Test
    void shouldMoveInvalidMessageToExceptionQueue() throws Exception {

        publish("{\"marker\": \"" + messageId + "\"}");

        int attempts = 0;
        boolean waiting = true;

        while (waiting) {
            assertTrue(attempts < MAX_ATTEMPTS, "The message is retried without limit");
            try {
                waiting = consumer.consumeNext(handler, WAIT_SECONDS);
            } catch (IllegalArgumentException exception) {
                attempts++;
            }
        }

        assertTrue(attempts > 1, "The message was not retried");
        assertTrue(handler.handled.isEmpty());
        assertEquals(1, awaitExceptionQueue());
    }

    private int awaitExceptionQueue() throws InterruptedException {

        Instant deadline = Instant.now().plus(MOVE_TIMEOUT);
        int found = removeFromExceptionQueue();

        while (found == 0 && Instant.now().isBefore(deadline)) {
            Thread.sleep(1000);
            found = removeFromExceptionQueue();
        }

        return found;
    }

    private String message() {

        return """
                {
                  "messageId": "%s",
                  "type": "TestEvent",
                  "schemaVersion": 1,
                  "aggregate": {"type": "Test", "id": "%s", "version": 1},
                  "occurredAt": "2027-01-10T12:00:00Z",
                  "correlationId": "%s",
                  "payload": {}
                }
                """.formatted(messageId, messageId, messageId);
    }

    private int countProcessed() {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM PROCESSED_MESSAGES WHERE MESSAGE_ID = ?",
                Integer.class,
                messageId.toString()
        );
    }

    private void publish(String content) throws SQLException {

        try (Connection driver = DriverManager.getConnection(
                jdbcUrl, "LOGIFLOW_DRIVER", driverPassword);
             CallableStatement statement = driver.prepareCall("""
                     DECLARE
                         options DBMS_AQ.ENQUEUE_OPTIONS_T;
                         properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                         queue_message_id RAW(16);
                         content JSON := JSON(?);
                     BEGIN
                         properties.exception_queue := 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_EQ';
                         DBMS_AQ.ENQUEUE(
                             queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q',
                             enqueue_options => options,
                             message_properties => properties,
                             payload => content,
                             msgid => queue_message_id
                         );
                         COMMIT;
                     END;
                     """)) {

            statement.setString(1, content);
            statement.execute();
        }
    }

    // Counts the messages of this test, then removes the last one found.
    // The exception queue keeps the subscriber that rejected the message.
    private int removeFromExceptionQueue() {

        return jdbcTemplate.execute("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    found_message_id RAW(16);
                    content JSON;
                    found_count NUMBER := 0;
                    message_marker VARCHAR2(100);
                    no_message EXCEPTION;
                    PRAGMA EXCEPTION_INIT(no_message, -25228);

                    PROCEDURE dequeue IS
                    BEGIN
                        DBMS_AQ.DEQUEUE(
                            queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_EQ',
                            dequeue_options => options,
                            message_properties => properties,
                            payload => content,
                            msgid => queue_message_id
                        );
                    END;
                BEGIN
                    options.consumer_name := 'DELIVERY_SERVICE';
                    options.dequeue_mode := DBMS_AQ.BROWSE;
                    options.navigation := DBMS_AQ.FIRST_MESSAGE;
                    options.wait := DBMS_AQ.NO_WAIT;
                    BEGIN
                        LOOP
                            dequeue;
                            options.navigation := DBMS_AQ.NEXT_MESSAGE;
                            SELECT JSON_VALUE(content, '$.marker')
                            INTO message_marker FROM dual;
                            IF message_marker = ? THEN
                                found_count := found_count + 1;
                                found_message_id := queue_message_id;
                            END IF;
                        END LOOP;
                    EXCEPTION
                        WHEN no_message THEN NULL;
                    END;
                    IF found_count > 0 THEN
                        options.dequeue_mode := DBMS_AQ.REMOVE;
                        options.msgid := found_message_id;
                        dequeue;
                    END IF;
                    ? := found_count;
                END;
                """, (CallableStatementCallback<Integer>) statement -> {

            statement.setString(1, messageId.toString());
            statement.registerOutParameter(2, Types.INTEGER);
            statement.execute();
            return statement.getInt(2);
        });
    }
}

package com.logiflow.delivery.integration.messaging.consumer;

import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;
import com.logiflow.delivery.infrastructure.messaging.consumer.MessageConsumer;
import com.logiflow.delivery.infrastructure.messaging.consumer.MessageHandler;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.SQLException;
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

    @Autowired
    private MessageConsumer consumer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${spring.datasource.url}")
    private String jdbcUrl;

    @Value("${ORACLE_DRIVER_PASSWORD}")
    private String driverPassword;

    private DriverQueue driverQueue;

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

    @BeforeEach
    void setup() {
        driverQueue = new DriverQueue(jdbcUrl, driverPassword, jdbcTemplate);
    }

    @AfterEach
    void cleanup() {

        jdbcTemplate.update(
                "DELETE FROM PROCESSED_MESSAGES WHERE MESSAGE_ID = ?", messageId.toString());
    }

    @Test
    void shouldApplyDuplicateMessageOnce() throws SQLException {

        driverQueue.publish(DriverQueue.message(messageId));
        driverQueue.publish(DriverQueue.message(messageId));

        assertTrue(consumer.consumeNext(handler, WAIT_SECONDS));
        assertTrue(consumer.consumeNext(handler, WAIT_SECONDS));
        assertFalse(consumer.consumeNext(handler, WAIT_SECONDS));

        assertEquals(List.of(messageId), handler.handled);
        assertEquals(1, countProcessed());
    }

    @Test
    void shouldRetryAfterFailure() throws SQLException {

        driverQueue.publish(DriverQueue.message(messageId));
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

        driverQueue.publish("{\"messageId\": \"" + messageId + "\"}");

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
        assertEquals(1, driverQueue.awaitRejected(messageId));
    }

    private int countProcessed() {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM PROCESSED_MESSAGES WHERE MESSAGE_ID = ?",
                Integer.class,
                messageId.toString()
        );
    }
}

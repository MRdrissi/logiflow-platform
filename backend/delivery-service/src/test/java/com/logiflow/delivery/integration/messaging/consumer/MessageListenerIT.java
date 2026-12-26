package com.logiflow.delivery.integration.messaging.consumer;

import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;
import com.logiflow.delivery.infrastructure.messaging.consumer.MessageHandler;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

// Stops and restarts the real listener. The queue keeps the messages meanwhile.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class MessageListenerIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    // Covers the delays between the attempts: 1 + 2 + 4 + 8 + 16 seconds.
    private static final Duration RETRY_TIMEOUT = Duration.ofSeconds(90);

    @Autowired
    @Qualifier("messageListener")
    private SmartLifecycle listener;

    @Autowired
    private ControlledHandler handler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${spring.datasource.url}")
    private String jdbcUrl;

    @Value("${ORACLE_DRIVER_PASSWORD}")
    private String driverPassword;

    private final List<UUID> messageIds = new ArrayList<>();
    private DriverQueue driverQueue;

    @TestConfiguration
    static class HandlerConfiguration {

        @Bean
        ControlledHandler controlledHandler() {
            return new ControlledHandler();
        }
    }

    static class ControlledHandler implements MessageHandler {

        private final List<UUID> received = new CopyOnWriteArrayList<>();
        private volatile UUID poisonId;
        private volatile UUID blockedId;
        private volatile CountDownLatch release = new CountDownLatch(0);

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

            received.add(message.messageId());

            if (message.messageId().equals(poisonId)) {
                throw new IllegalStateException("Forced failure");
            }

            if (message.messageId().equals(blockedId)) {
                try {
                    release.await();
                } catch (InterruptedException exception) {
                    throw new IllegalStateException("Interrupted", exception);
                }
            }
        }

        private long count(UUID messageId) {
            return received.stream().filter(messageId::equals).count();
        }
    }

    // The listener starts with the context: each test starts it when needed.
    @BeforeEach
    void setup() {

        listener.stop();
        driverQueue = new DriverQueue(jdbcUrl, driverPassword, jdbcTemplate);
    }

    // A running listener would take the messages of the other test classes.
    @AfterEach
    void cleanup() {

        handler.release.countDown();
        listener.stop();

        for (UUID messageId : messageIds) {
            jdbcTemplate.update(
                    "DELETE FROM PROCESSED_MESSAGES WHERE MESSAGE_ID = ?", messageId.toString());
        }
    }

    @Test
    void shouldProcessWaitingMessageAfterRestart() throws Exception {

        UUID first = newMessageId();
        UUID second = newMessageId();

        listener.start();
        driverQueue.publish(DriverQueue.message(first));
        await(TIMEOUT, () -> isProcessed(first));

        listener.stop();
        driverQueue.publish(DriverQueue.message(second));
        assertFalse(isProcessed(second));

        listener.start();
        await(TIMEOUT, () -> isProcessed(second));

        assertEquals(1, handler.count(first));
        assertEquals(1, handler.count(second));
    }

    @Test
    void shouldCompleteCurrentMessageBeforeStopping() throws Exception {

        UUID current = newMessageId();
        UUID next = newMessageId();

        handler.release = new CountDownLatch(1);
        handler.blockedId = current;

        listener.start();
        driverQueue.publish(DriverQueue.message(current));
        await(TIMEOUT, () -> handler.count(current) == 1);

        CompletableFuture<Void> stopping = CompletableFuture.runAsync(listener::stop);
        await(TIMEOUT, () -> !listener.isRunning());
        assertFalse(stopping.isDone(), "The listener did not wait for the current message");
        assertFalse(isProcessed(current));

        handler.release.countDown();
        stopping.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        assertTrue(isProcessed(current));

        driverQueue.publish(DriverQueue.message(next));
        listener.start();
        await(TIMEOUT, () -> isProcessed(next));

        assertEquals(1, handler.count(current));
    }

    @Test
    void shouldContinueAfterPoisonMessage() throws Exception {

        UUID poison = newMessageId();
        UUID valid = newMessageId();

        handler.poisonId = poison;

        listener.start();
        driverQueue.publish(DriverQueue.message(poison));
        await(TIMEOUT, () -> handler.count(poison) == 1);

        driverQueue.publish(DriverQueue.message(valid));
        await(RETRY_TIMEOUT, () -> isProcessed(valid));

        assertEquals(1, driverQueue.awaitRejected(poison));
        assertFalse(isProcessed(poison));
        assertTrue(handler.count(poison) > 1, "The message was not retried");
        assertEquals(1, handler.count(valid));
    }

    private UUID newMessageId() {

        UUID messageId = UUID.randomUUID();
        messageIds.add(messageId);
        return messageId;
    }

    // True only once the consumer transaction is committed.
    private boolean isProcessed(UUID messageId) {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM PROCESSED_MESSAGES WHERE MESSAGE_ID = ?",
                Integer.class,
                messageId.toString()
        ) == 1;
    }

    private void await(Duration timeout, BooleanSupplier condition) throws InterruptedException {

        Instant deadline = Instant.now().plus(timeout);

        while (!condition.getAsBoolean()) {
            assertTrue(Instant.now().isBefore(deadline), "Condition not reached in time");
            Thread.sleep(100);
        }
    }
}

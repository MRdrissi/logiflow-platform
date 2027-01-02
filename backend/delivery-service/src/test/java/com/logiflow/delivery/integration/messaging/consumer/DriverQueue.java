package com.logiflow.delivery.integration.messaging.consumer;

import org.springframework.jdbc.core.CallableStatementCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Types;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

// DRIVER_EVENTS_Q for the tests: publishes as LOGIFLOW_DRIVER and reads the
// exception queue as the Delivery Service.
class DriverQueue {

    // Oracle may move the rejected message after the last rollback, not during it.
    private static final Duration MOVE_TIMEOUT = Duration.ofSeconds(60);

    private final String jdbcUrl;
    private final String driverPassword;
    private final JdbcTemplate jdbcTemplate;

    DriverQueue(String jdbcUrl, String driverPassword, JdbcTemplate jdbcTemplate) {
        this.jdbcUrl = jdbcUrl;
        this.driverPassword = driverPassword;
        this.jdbcTemplate = jdbcTemplate;
    }

    // Minimal message following the envelope of the messaging contract v1.
    static String message(UUID messageId) {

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

    void publish(String content) throws SQLException {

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
                         ? := queue_message_id;
                     END;
                     """)) {

            statement.setString(1, content);
            statement.registerOutParameter(2, Types.VARBINARY);
            statement.execute();
            removeNotificationCopy(statement.getBytes(2));
        }
    }

    // The Notification Service of the local platform would reject the test message.
    private void removeNotificationCopy(byte[] queueMessageId) {
        jdbcTemplate.update("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    content JSON;
                BEGIN
                    options.consumer_name := 'NOTIFICATION_SERVICE';
                    options.wait := DBMS_AQ.NO_WAIT;
                    options.msgid := ?;
                    DBMS_AQ.DEQUEUE(
                        queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q',
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => queue_message_id
                    );
                    COMMIT;
                END;
                """, queueMessageId);
    }

    // Returns the number of copies found in the exception queue.
    int awaitRejected(UUID messageId) throws InterruptedException {

        Instant deadline = Instant.now().plus(MOVE_TIMEOUT);
        int found = removeRejected(messageId);

        while (found == 0 && Instant.now().isBefore(deadline)) {
            Thread.sleep(1000);
            found = removeRejected(messageId);
        }

        return found;
    }

    // Counts the copies of the message, then removes the last one found.
    // The exception queue keeps the subscriber that rejected the message.
    private int removeRejected(UUID messageId) {

        return jdbcTemplate.execute("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    found_message_id RAW(16);
                    content JSON;
                    found_count NUMBER := 0;
                    rejected_id VARCHAR2(100);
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
                            SELECT JSON_VALUE(content, '$.messageId')
                            INTO rejected_id FROM dual;
                            IF rejected_id = ? THEN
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

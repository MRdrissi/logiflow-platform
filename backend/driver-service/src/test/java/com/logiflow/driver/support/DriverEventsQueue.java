package com.logiflow.driver.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

// Reads DRIVER_EVENTS_Q as LOGIFLOW_DELIVERY: the Driver Service cannot read its own queue.
// The filter selects the messages of the test: the others are never removed.
public final class DriverEventsQueue implements AutoCloseable {

    private static final int NO_MESSAGE = 25228;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Connection delivery;

    private record QueuedMessage(byte[] queueMessageId, JsonNode content) {
    }

    public DriverEventsQueue(String jdbcUrl, String password) throws SQLException {
        delivery = DriverManager.getConnection(jdbcUrl, "LOGIFLOW_DELIVERY", password);
        delivery.setAutoCommit(false);
    }

    public List<JsonNode> messages(Predicate<JsonNode> filter) throws SQLException {
        return browse(filter).stream().map(QueuedMessage::content).toList();
    }

    public void remove(Predicate<JsonNode> filter) throws SQLException {
        for (QueuedMessage message : browse(filter)) {
            remove(message.queueMessageId(), "DELIVERY_SERVICE");
            // Its copy would become a notification on the local platform.
            remove(message.queueMessageId(), "NOTIFICATION_SERVICE");
        }
        delivery.commit();
    }

    @Override
    public void close() throws SQLException {
        delivery.close();
    }

    private List<QueuedMessage> browse(Predicate<JsonNode> filter) throws SQLException {

        List<QueuedMessage> messages = new ArrayList<>();
        boolean first = true;

        try (CallableStatement statement = delivery.prepareCall("""
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    queue_message_id RAW(16);
                    content JSON;
                    text CLOB;
                BEGIN
                    options.consumer_name := 'DELIVERY_SERVICE';
                    options.dequeue_mode := DBMS_AQ.BROWSE;
                    options.wait := DBMS_AQ.NO_WAIT;
                    options.navigation := CASE ? WHEN 1 THEN DBMS_AQ.FIRST_MESSAGE
                                                 ELSE DBMS_AQ.NEXT_MESSAGE END;
                    DBMS_AQ.DEQUEUE(
                        queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q',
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

            statement.registerOutParameter(2, Types.VARBINARY);
            statement.registerOutParameter(3, Types.CLOB);

            while (true) {
                statement.setInt(1, first ? 1 : 0);
                statement.execute();
                first = false;

                QueuedMessage message = new QueuedMessage(
                        statement.getBytes(2), JSON.readTree(statement.getString(3)));

                if (filter.test(message.content())) {
                    messages.add(message);
                }
            }
        } catch (SQLException exception) {
            if (exception.getErrorCode() != NO_MESSAGE) {
                throw exception;
            }
            return messages;
        } finally {
            delivery.rollback();
        }
    }

    private void remove(byte[] queueMessageId, String subscriber) throws SQLException {

        try (CallableStatement statement = delivery.prepareCall("""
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
                        queue_name => 'LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q',
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => queue_message_id
                    );
                END;
                """)) {

            statement.setString(1, subscriber);
            statement.setBytes(2, queueMessageId);
            statement.execute();
        }
    }
}

package com.logiflow.delivery.infrastructure.messaging.consumer;

import com.logiflow.delivery.infrastructure.messaging.MessageEnvelope;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.CallableStatementCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.CallableStatement;
import java.sql.SQLException;
import java.sql.Types;

// The dequeue, the deduplication and the business effect share one transaction.
// After a rollback, Oracle counts the attempt, then moves the message to the
// exception queue named by its publisher once the retry limit is reached.
@Component
public class MessageConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(MessageConsumer.class);
    private static final int NO_MESSAGE = 25228;

    private static final String DEQUEUE = """
            DECLARE
                options DBMS_AQ.DEQUEUE_OPTIONS_T;
                properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                queue_message_id RAW(16);
                content JSON;
                text CLOB;
            BEGIN
                options.consumer_name := ?;
                options.visibility := DBMS_AQ.ON_COMMIT;
                options.navigation := DBMS_AQ.FIRST_MESSAGE;
                options.wait := ?;
                DBMS_AQ.DEQUEUE(
                    queue_name => ?,
                    dequeue_options => options,
                    message_properties => properties,
                    payload => content,
                    msgid => queue_message_id
                );
                SELECT JSON_SERIALIZE(content RETURNING CLOB) INTO text FROM dual;
                ? := RAWTOHEX(queue_message_id);
                ? := text;
            END;
            """;

    private static final String REGISTER = """
            INSERT INTO PROCESSED_MESSAGES (MESSAGE_ID, MESSAGE_TYPE)
            VALUES (?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    MessageConsumer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private record QueuedMessage(String queueMessageId, String content) {
    }

    // Returns false when no message arrived during the wait.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean consumeNext(MessageHandler handler, int waitSeconds) {

        QueuedMessage queued = dequeue(handler, waitSeconds);

        if (queued == null) {
            return false;
        }

        try {
            process(MessageEnvelope.parse(queued.content()), handler);
        } catch (RuntimeException exception) {
            LOG.warn("Message rejected: queue={}, queueMessageId={}",
                    handler.queue(), queued.queueMessageId(), exception);
            throw exception;
        }

        return true;
    }

    private void process(MessageEnvelope message, MessageHandler handler) {

        try {
            jdbcTemplate.update(REGISTER, message.messageId().toString(), message.type());
        } catch (DuplicateKeyException exception) {
            LOG.info("Duplicate message ignored: messageId={}, type={}",
                    message.messageId(), message.type());
            return;
        }

        handler.handle(message);

        LOG.info("Message processed: messageId={}, type={}, correlationId={}",
                message.messageId(), message.type(), message.correlationId());
    }

    private QueuedMessage dequeue(MessageHandler handler, int waitSeconds) {

        return jdbcTemplate.execute(DEQUEUE, (CallableStatementCallback<QueuedMessage>) statement -> {

            statement.setString(1, handler.subscriber());
            statement.setInt(2, waitSeconds);
            statement.setString(3, handler.queue());
            statement.registerOutParameter(4, Types.VARCHAR);
            statement.registerOutParameter(5, Types.CLOB);

            return executeDequeue(statement);
        });
    }

    private QueuedMessage executeDequeue(CallableStatement statement) throws SQLException {

        try {
            statement.execute();
        } catch (SQLException exception) {
            if (exception.getErrorCode() == NO_MESSAGE) {
                return null;
            }
            throw exception;
        }

        return new QueuedMessage(statement.getString(4), statement.getString(5));
    }
}

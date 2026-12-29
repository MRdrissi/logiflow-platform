package com.logiflow.delivery.integration.messaging;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class MessagingAccessIT {

    private static final String DELIVERY_QUEUE = "LOGIFLOW_MESSAGING.DELIVERY_EVENTS_Q";
    private static final String DRIVER_QUEUE = "LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q";

    private static final int INSUFFICIENT_PRIVILEGES = 1031;
    private static final int NO_MESSAGE = 25228;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldPublishToDeliveryQueue() {

        assertDoesNotThrow(() -> enqueue(DELIVERY_QUEUE));
    }

    @Test
    void shouldReadDriverQueue() {

        try {
            browse(DRIVER_QUEUE, "DELIVERY_SERVICE");
        } catch (DataAccessException exception) {
            assertEquals(NO_MESSAGE, errorCode(exception), exception::getMessage);
        }
    }

    @Test
    void shouldNotReadDeliveryQueue() {

        assertAccessDenied(() -> browse(DELIVERY_QUEUE, "DRIVER_SERVICE"));
    }

    @Test
    void shouldNotPublishToDriverQueue() {

        assertAccessDenied(() -> enqueue(DRIVER_QUEUE));
    }

    @Test
    void shouldNotAdministerQueues() {

        Integer result = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM all_tab_privs
                WHERE table_name = 'DBMS_AQADM'
                  AND grantee IN (USER, 'PUBLIC')
                """,
                Integer.class
        );

        assertEquals(0, result);
    }

    // The test transaction is rolled back: no message remains in the queue.
    private void enqueue(String queue) {

        jdbcTemplate.update(
                """
                DECLARE
                    options DBMS_AQ.ENQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    message_id RAW(16);
                    content JSON := JSON(?);
                BEGIN
                    DBMS_AQ.ENQUEUE(
                        queue_name => ?,
                        enqueue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => message_id
                    );
                END;
                """,
                "{\"test\": true}",
                queue
        );
    }

    // BROWSE neither consumes a message nor increments its retry count.
    private void browse(String queue, String subscriber) {

        jdbcTemplate.update(
                """
                DECLARE
                    options DBMS_AQ.DEQUEUE_OPTIONS_T;
                    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
                    message_id RAW(16);
                    content JSON;
                BEGIN
                    options.consumer_name := ?;
                    options.dequeue_mode := DBMS_AQ.BROWSE;
                    options.navigation := DBMS_AQ.FIRST_MESSAGE;
                    options.wait := DBMS_AQ.NO_WAIT;
                    DBMS_AQ.DEQUEUE(
                        queue_name => ?,
                        dequeue_options => options,
                        message_properties => properties,
                        payload => content,
                        msgid => message_id
                    );
                END;
                """,
                subscriber,
                queue
        );
    }

    private void assertAccessDenied(Runnable operation) {

        DataAccessException exception = assertThrows(
                DataAccessException.class,
                operation::run
        );

        assertEquals(
                INSUFFICIENT_PRIVILEGES,
                errorCode(exception),
                exception::getMessage
        );
    }

    private int errorCode(DataAccessException exception) {

        return assertInstanceOf(
                SQLException.class,
                exception.getCause()
        ).getErrorCode();
    }
}

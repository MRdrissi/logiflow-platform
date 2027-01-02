-- Messaging owner and TxEventQ queues. Run as SYSTEM by init-schemas.sh.
-- Existing queues and pending messages are preserved.

DECLARE
    messaging_owner CONSTANT VARCHAR2(30) := 'LOGIFLOW_MESSAGING';
    user_count NUMBER;

    FUNCTION queue_exists(queue IN VARCHAR2) RETURN BOOLEAN IS
        queue_count NUMBER;
    BEGIN
        SELECT COUNT(*)
        INTO queue_count
        FROM dba_queues
        WHERE owner = messaging_owner
          AND name = queue;

        RETURN queue_count > 0;
    END;

    -- Starting an enabled operation again raises ORA-24210.
    PROCEDURE start_queue(queue IN VARCHAR2) IS
        enqueue_state VARCHAR2(10);
        dequeue_state VARCHAR2(10);
    BEGIN
        SELECT TRIM(enqueue_enabled), TRIM(dequeue_enabled)
        INTO enqueue_state, dequeue_state
        FROM dba_queues
        WHERE owner = messaging_owner
          AND name = queue;

        IF enqueue_state <> 'YES' OR dequeue_state <> 'YES' THEN
            DBMS_AQADM.START_QUEUE(
                queue_name => messaging_owner || '.' || queue,
                enqueue => enqueue_state <> 'YES',
                dequeue => dequeue_state <> 'YES'
            );
        END IF;
    END;

    PROCEDURE provision_queue(domain IN VARCHAR2) IS
        main_queue VARCHAR2(60) := domain || '_EVENTS_Q';
        exception_queue VARCHAR2(60) := domain || '_EVENTS_EQ';
    BEGIN
        IF NOT queue_exists(main_queue) THEN
            DBMS_AQADM.CREATE_TRANSACTIONAL_EVENT_QUEUE(
                queue_name => messaging_owner || '.' || main_queue,
                multiple_consumers => TRUE,
                max_retries => 5,
                queue_payload_type => 'JSON'
            );
        END IF;

        -- Checked separately, so that an interrupted run can be completed.
        IF NOT queue_exists(exception_queue) THEN
            DBMS_AQADM.CREATE_EQ_EXCEPTION_QUEUE(
                messaging_owner || '.' || main_queue,
                messaging_owner || '.' || exception_queue
            );
        END IF;

        -- Oracle starts the exception queue at creation, for dequeue only.
        start_queue(main_queue);

        DBMS_OUTPUT.PUT_LINE(
            'Queues ready: ' || main_queue || ', ' || exception_queue
        );
    END;
BEGIN
    SELECT COUNT(*)
    INTO user_count
    FROM dba_users
    WHERE username = messaging_owner;

    -- The owner has no password and no CREATE SESSION: nobody connects to it.
    IF user_count = 0 THEN
        EXECUTE IMMEDIATE
            'CREATE USER LOGIFLOW_MESSAGING
             NO AUTHENTICATION
             DEFAULT TABLESPACE USERS
             TEMPORARY TABLESPACE TEMP
             QUOTA 1G ON USERS';
    END IF;

    provision_queue('DELIVERY');
    provision_queue('DRIVER');
    provision_queue('TRACKING');
END;
/

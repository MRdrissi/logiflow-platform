-- Each consumer reads the exception queue of the queue it consumes.
-- Run as SYSTEM by init-schemas.sh.

DECLARE
    PROCEDURE grant_exception_access(
        queue IN VARCHAR2,
        service_schema IN VARCHAR2
    ) IS
    BEGIN
        DBMS_AQADM.GRANT_QUEUE_PRIVILEGE(
            privilege => 'DEQUEUE',
            queue_name => 'LOGIFLOW_MESSAGING.' || queue,
            grantee => service_schema,
            grant_option => FALSE
        );

        DBMS_OUTPUT.PUT_LINE(
            'DEQUEUE on ' || queue || ' granted to ' || service_schema
        );
    END;
BEGIN
    grant_exception_access('DELIVERY_EVENTS_EQ', 'LOGIFLOW_DRIVER');
    grant_exception_access('DRIVER_EVENTS_EQ', 'LOGIFLOW_DELIVERY');

    grant_exception_access('DELIVERY_EVENTS_EQ', 'LOGIFLOW_TRACKING');
    grant_exception_access('DRIVER_EVENTS_EQ', 'LOGIFLOW_TRACKING');
    grant_exception_access('TRACKING_EVENTS_EQ', 'LOGIFLOW_DRIVER');

    grant_exception_access('DELIVERY_EVENTS_EQ', 'LOGIFLOW_NOTIFICATION');
    grant_exception_access('DRIVER_EVENTS_EQ', 'LOGIFLOW_NOTIFICATION');
END;
/

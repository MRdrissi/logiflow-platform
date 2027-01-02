-- Minimal queue privileges. Run as SYSTEM by init-schemas.sh.
-- Services never receive DBMS_AQADM or a privilege on every queue.

GRANT EXECUTE ON SYS.DBMS_AQ TO LOGIFLOW_DELIVERY;
GRANT EXECUTE ON SYS.DBMS_AQ TO LOGIFLOW_DRIVER;
GRANT EXECUTE ON SYS.DBMS_AQ TO LOGIFLOW_TRACKING;
GRANT EXECUTE ON SYS.DBMS_AQ TO LOGIFLOW_NOTIFICATION;

DECLARE
    PROCEDURE grant_access(
        queue_privilege IN VARCHAR2,
        queue IN VARCHAR2,
        service_schema IN VARCHAR2
    ) IS
    BEGIN
        DBMS_AQADM.GRANT_QUEUE_PRIVILEGE(
            privilege => queue_privilege,
            queue_name => 'LOGIFLOW_MESSAGING.' || queue,
            grantee => service_schema,
            grant_option => FALSE
        );

        DBMS_OUTPUT.PUT_LINE(
            queue_privilege || ' on ' || queue || ' granted to ' || service_schema
        );
    END;
BEGIN
    grant_access('ENQUEUE', 'DELIVERY_EVENTS_Q', 'LOGIFLOW_DELIVERY');
    grant_access('DEQUEUE', 'DELIVERY_EVENTS_Q', 'LOGIFLOW_DRIVER');

    grant_access('ENQUEUE', 'DRIVER_EVENTS_Q', 'LOGIFLOW_DRIVER');
    grant_access('DEQUEUE', 'DRIVER_EVENTS_Q', 'LOGIFLOW_DELIVERY');

    grant_access('DEQUEUE', 'DELIVERY_EVENTS_Q', 'LOGIFLOW_TRACKING');
    grant_access('DEQUEUE', 'DRIVER_EVENTS_Q', 'LOGIFLOW_TRACKING');

    grant_access('ENQUEUE', 'TRACKING_EVENTS_Q', 'LOGIFLOW_TRACKING');
    grant_access('DEQUEUE', 'TRACKING_EVENTS_Q', 'LOGIFLOW_DRIVER');

    grant_access('DEQUEUE', 'DELIVERY_EVENTS_Q', 'LOGIFLOW_NOTIFICATION');
    grant_access('DEQUEUE', 'DRIVER_EVENTS_Q', 'LOGIFLOW_NOTIFICATION');
END;
/

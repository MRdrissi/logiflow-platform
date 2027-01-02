-- Durable subscribers. Run as SYSTEM by init-schemas.sh.
-- A message is kept until each subscriber of its queue has consumed it.

DECLARE
    already_subscribed EXCEPTION;
    PRAGMA EXCEPTION_INIT(already_subscribed, -24034);

    PROCEDURE provision_subscriber(
        queue IN VARCHAR2,
        subscriber_name IN VARCHAR2
    ) IS
    BEGIN
        DBMS_AQADM.ADD_SUBSCRIBER(
            queue_name => 'LOGIFLOW_MESSAGING.' || queue,
            subscriber => SYS.AQ$_AGENT(subscriber_name, NULL, NULL)
        );

        DBMS_OUTPUT.PUT_LINE(
            'Subscriber created: ' || subscriber_name || ' on ' || queue
        );
    EXCEPTION
        WHEN already_subscribed THEN
            DBMS_OUTPUT.PUT_LINE(
                'Subscriber already exists: ' || subscriber_name || ' on ' || queue
            );
    END;
BEGIN
    provision_subscriber('DELIVERY_EVENTS_Q', 'DRIVER_SERVICE');
    provision_subscriber('DRIVER_EVENTS_Q', 'DELIVERY_SERVICE');

    provision_subscriber('DELIVERY_EVENTS_Q', 'TRACKING_SERVICE');
    provision_subscriber('DRIVER_EVENTS_Q', 'TRACKING_SERVICE');
    provision_subscriber('TRACKING_EVENTS_Q', 'DRIVER_SERVICE');

    -- Receives the messages published after its creation only.
    provision_subscriber('DELIVERY_EVENTS_Q', 'NOTIFICATION_SERVICE');
    provision_subscriber('DRIVER_EVENTS_Q', 'NOTIFICATION_SERVICE');
END;
/

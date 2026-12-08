BEGIN
    IF SYS_CONTEXT('USERENV', 'SESSION_USER') <> 'LOGIFLOW_DELIVERY'
        OR SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') <> 'LOGIFLOW_DELIVERY'
        OR SYS_CONTEXT('USERENV', 'CON_NAME') <> 'FREEPDB1'
    THEN
        RAISE_APPLICATION_ERROR(
                -20001,
                'Invalid Delivery Service database configuration'
        );
    END IF;
END;
/
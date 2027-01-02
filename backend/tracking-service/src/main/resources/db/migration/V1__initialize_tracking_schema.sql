BEGIN
    IF SYS_CONTEXT('USERENV', 'SESSION_USER') <> 'LOGIFLOW_TRACKING'
        OR SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') <> 'LOGIFLOW_TRACKING'
        OR SYS_CONTEXT('USERENV', 'CON_NAME') <> 'FREEPDB1'
    THEN
        RAISE_APPLICATION_ERROR(
                -20001,
                'Invalid Tracking Service database configuration'
        );
    END IF;
END;
/

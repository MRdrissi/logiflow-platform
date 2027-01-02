-- Raises the storage limit of a database created with 1 GB, before its new queues.
-- Each partition of a queue reserves 8 MB: once the limit is reached, publishing
-- fails with ORA-01536. Run as SYSTEM by init-schemas.sh.

DECLARE
    user_count NUMBER;
BEGIN
    SELECT COUNT(*)
    INTO user_count
    FROM dba_users
    WHERE username = 'LOGIFLOW_MESSAGING';

    IF user_count > 0 THEN
        EXECUTE IMMEDIATE 'ALTER USER LOGIFLOW_MESSAGING QUOTA 4G ON USERS';
    END IF;
END;
/

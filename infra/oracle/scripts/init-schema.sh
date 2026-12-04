#!/usr/bin/env bash

set -euo pipefail

# Validate the application password.
if [[ ! "${ORACLE_APP_PASSWORD:-}" =~ ^[a-f0-9]{64}$ ]]; then
    echo "ORACLE_APP_PASSWORD must contain 64 lowercase hexadecimal characters" >&2
    exit 1
fi

echo "Initializing LogiFlow Oracle schema..."

sqlplus -s -L / as sysdba <<SQL
WHENEVER OSERROR EXIT FAILURE
WHENEVER SQLERROR EXIT FAILURE

SET ECHO OFF
SET VERIFY OFF
SET DEFINE OFF

ALTER SESSION SET CONTAINER = FREEPDB1;

SET SERVEROUTPUT ON SIZE UNLIMITED

DECLARE
    user_count NUMBER;
BEGIN
    SELECT COUNT(*)
    INTO user_count
    FROM dba_users
    WHERE username = 'LOGIFLOW_APP';

    IF user_count = 0 THEN
        EXECUTE IMMEDIATE
            'CREATE USER LOGIFLOW_APP
             IDENTIFIED BY "${ORACLE_APP_PASSWORD}"
             DEFAULT TABLESPACE USERS
             TEMPORARY TABLESPACE TEMP
             QUOTA 1G ON USERS
             ACCOUNT UNLOCK';

        DBMS_OUTPUT.PUT_LINE('Application user created.');
    ELSE
        DBMS_OUTPUT.PUT_LINE('Application user already exists.');
    END IF;
END;
/

GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE
TO LOGIFLOW_APP;

EXIT SUCCESS
SQL

echo "Validating application connection..."

sqlplus -s -L /nolog <<SQL
WHENEVER OSERROR EXIT FAILURE
WHENEVER SQLERROR EXIT FAILURE

SET ECHO OFF
SET VERIFY OFF
SET DEFINE OFF

CONNECT LOGIFLOW_APP/"${ORACLE_APP_PASSWORD}"@"//127.0.0.1:1521/FREEPDB1"

SHOW USER
SHOW CON_NAME

SELECT 'Connection successful' AS status FROM dual;

EXIT SUCCESS
SQL

echo "Oracle schema initialization completed successfully."
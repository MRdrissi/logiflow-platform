#!/usr/bin/env bash

set -euo pipefail

# Database configuration.
ORACLE_CONNECT_STRING="//oracle-db:1521/FREEPDB1"

# Validate credentials before provisioning any schema.
validate_password() {
    local variable_name="$1"
    local password="${!variable_name:-}"

    if [[ ! "$password" =~ ^[a-f0-9]{64}$ ]]; then
        echo "$variable_name must contain 64 lowercase hexadecimal characters" >&2
        exit 1
    fi
}

if [[ -z "${ORACLE_ADMIN_PASSWORD:-}" ]]; then
    echo "ORACLE_ADMIN_PASSWORD is required" >&2
    exit 1
fi

if [[ "$ORACLE_ADMIN_PASSWORD" == *'"'* ||
      "$ORACLE_ADMIN_PASSWORD" == *$'\n'* ||
      "$ORACLE_ADMIN_PASSWORD" == *$'\r'* ]]; then
    echo "Unsupported characters in Oracle administrator password" >&2
    exit 1
fi

validate_password ORACLE_APP_PASSWORD
validate_password ORACLE_DELIVERY_PASSWORD

# Provision a dedicated Oracle schema.
provision_schema() {
    local username="$1"
    local password="$2"

    if [[ ! "$username" =~ ^LOGIFLOW_[A-Z0-9_]+$ ]]; then
        echo "Invalid schema name" >&2
        exit 1
    fi

    echo "Provisioning schema: $username"

    sqlplus -s -L /nolog <<SQL
WHENEVER OSERROR EXIT FAILURE
WHENEVER SQLERROR EXIT FAILURE

SET ECHO OFF
SET VERIFY OFF
SET DEFINE OFF

CONNECT SYSTEM/"${ORACLE_ADMIN_PASSWORD}"@"${ORACLE_CONNECT_STRING}"

SET SERVEROUTPUT ON SIZE UNLIMITED

DECLARE
    user_count NUMBER;
BEGIN
    IF SYS_CONTEXT('USERENV', 'SESSION_USER') <> 'SYSTEM'
       OR SYS_CONTEXT('USERENV', 'CON_NAME') <> 'FREEPDB1'
    THEN
        RAISE_APPLICATION_ERROR(-20001, 'Invalid provisioning session');
    END IF;

    SELECT COUNT(*)
    INTO user_count
    FROM dba_users
    WHERE username = '${username}';

    IF user_count = 0 THEN
        EXECUTE IMMEDIATE
            'CREATE USER ${username}
             IDENTIFIED BY "${password}"
             DEFAULT TABLESPACE USERS
             TEMPORARY TABLESPACE TEMP
             QUOTA 1G ON USERS
             ACCOUNT UNLOCK';

        DBMS_OUTPUT.PUT_LINE('Schema created: ${username}');
    ELSE
        DBMS_OUTPUT.PUT_LINE('Schema already exists: ${username}');
    END IF;
END;
/

GRANT CREATE SESSION, CREATE TABLE, CREATE SEQUENCE
TO ${username};

EXIT SUCCESS
SQL

    echo "Validating connection: $username"

    sqlplus -s -L /nolog <<SQL
WHENEVER OSERROR EXIT FAILURE
WHENEVER SQLERROR EXIT FAILURE

SET ECHO OFF
SET VERIFY OFF
SET DEFINE OFF

CONNECT ${username}/"${password}"@"${ORACLE_CONNECT_STRING}"

BEGIN
    IF SYS_CONTEXT('USERENV', 'SESSION_USER') <> '${username}'
       OR SYS_CONTEXT('USERENV', 'CON_NAME') <> 'FREEPDB1'
    THEN
        RAISE_APPLICATION_ERROR(-20002, 'Invalid application session');
    END IF;
END;
/

SELECT 'Connection successful: ${username}' AS status
FROM dual;

EXIT SUCCESS
SQL

    echo "Schema ready: $username"
}

# Schema registry.
echo "Initializing LogiFlow Oracle schemas..."

provision_schema LOGIFLOW_APP "$ORACLE_APP_PASSWORD"
provision_schema LOGIFLOW_DELIVERY "$ORACLE_DELIVERY_PASSWORD"

echo "All Oracle schemas initialized successfully."
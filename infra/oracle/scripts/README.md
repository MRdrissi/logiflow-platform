# Oracle Schema Initialization

## Purpose

The `init-schema.sh` script provisions the LogiFlow
application user and schema in `FREEPDB1`.

## Configuration

Set `ORACLE_APP_PASSWORD` in the local `.env` file.

The password must contain exactly 64 lowercase
hexadecimal characters.

Never commit passwords or credentials.

## Usage

Run the following commands from the repository root:

```powershell
docker compose up -d --wait oracle-db
docker compose exec -T oracle-db bash /opt/logiflow/oracle/scripts/init-schema.sh
```

The script must be executed manually after the initial
Oracle deployment or after recreating the database volume.

## Behavior

- Creates the `LOGIFLOW_APP` user and schema if missing.
- Grants `CREATE SESSION`, `CREATE TABLE` and `CREATE SEQUENCE`.
- Assigns a 1 GiB quota on the `USERS` tablespace at creation.
- Validates the application connection to `FREEPDB1`.
- Preserves existing data and passwords.

## Limitations

The script is idempotent and can be executed repeatedly.

Existing passwords are not automatically updated.
Schema migrations are managed separately.
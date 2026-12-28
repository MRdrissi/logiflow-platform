# Oracle Schema Provisioning

## Overview

The `oracle-init` one-shot container provisions
all LogiFlow schemas in Oracle FREEPDB1.

| Service | Schema | Password variable |
| --- | --- | --- |
| API | LOGIFLOW_APP | ORACLE_APP_PASSWORD |
| Delivery Service | LOGIFLOW_DELIVERY | ORACLE_DELIVERY_PASSWORD |

Application passwords must contain exactly
64 lowercase hexadecimal characters.

Configure credentials in the local `.env` file.
Never commit credentials.

## Startup

From the repository root:

```powershell
docker compose up -d
```

Docker Compose automatically:

1. Waits for Oracle to become healthy.
2. Runs `oracle-init`.
3. Starts dependent services after successful provisioning.

## Manual Provisioning

```powershell
docker compose up -d --wait oracle-db
docker compose run --rm --no-deps oracle-init
```

The script is idempotent. Existing users, passwords
and data are preserved.

Existing database passwords must match `.env`.

## Adding a Schema

1. Add its password variable to `.env.example`
   and the local `.env`.
2. Expose the variable to `oracle-init` in Compose.
3. Validate the password in `init-schemas.sh`.
4. Register the schema using `provision_schema`.
5. Configure the service to depend on `oracle-init`.

## Responsibilities

- Oracle: database storage.
- Oracle Init: users, quotas and privileges.
- Flyway: service-specific schema migrations.

Each microservice owns its schema and its
independent Flyway migration history.
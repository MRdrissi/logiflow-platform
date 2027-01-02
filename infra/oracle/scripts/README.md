# Oracle Schema Provisioning

## Overview

The `oracle-init` one-shot container provisions
all LogiFlow schemas and TxEventQ queues in Oracle FREEPDB1.

| Service | Schema | Password variable |
| --- | --- | --- |
| API | LOGIFLOW_APP | ORACLE_APP_PASSWORD |
| Delivery Service | LOGIFLOW_DELIVERY | ORACLE_DELIVERY_PASSWORD |
| Driver Service | LOGIFLOW_DRIVER | ORACLE_DRIVER_PASSWORD |
| Tracking Service | LOGIFLOW_TRACKING | ORACLE_TRACKING_PASSWORD |
| Notification Service | LOGIFLOW_NOTIFICATION | ORACLE_NOTIFICATION_PASSWORD |
| Messaging | LOGIFLOW_MESSAGING | None, no connection allowed |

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

## Messaging

The `messaging/` scripts run after the schemas, in numeric order:

| Script | Content |
| --- | --- |
| `00-storage-quota.sql` | Storage limit of 4 GB for a database created with 1 GB |
| `01-queues.sql` | Owner `LOGIFLOW_MESSAGING`, event and exception queues |
| `02-subscribers.sql` | One durable subscriber per queue and consuming service |
| `03-privileges.sql` | `ENQUEUE` or `DEQUEUE`, queue by queue |
| `04-exception-privileges.sql` | `DEQUEUE` on the exception queue of each consumed queue |

### Naming Convention

| Object | Format | Example |
| --- | --- | --- |
| Event queue | `<DOMAIN>_EVENTS_Q` | `DELIVERY_EVENTS_Q` |
| Exception queue | `<DOMAIN>_EVENTS_EQ` | `DELIVERY_EVENTS_EQ` |
| Subscriber | `<SERVICE>_SERVICE` | `DRIVER_SERVICE` |

The domain is the one that publishes the events. Always qualify
queue names with `LOGIFLOW_MESSAGING`.

### Access

| Queue | ENQUEUE | DEQUEUE | Subscriber |
| --- | --- | --- | --- |
| `DELIVERY_EVENTS_Q` | LOGIFLOW_DELIVERY | LOGIFLOW_DRIVER, LOGIFLOW_TRACKING, LOGIFLOW_NOTIFICATION | `DRIVER_SERVICE`, `TRACKING_SERVICE`, `NOTIFICATION_SERVICE` |
| `DRIVER_EVENTS_Q` | LOGIFLOW_DRIVER | LOGIFLOW_DELIVERY, LOGIFLOW_TRACKING, LOGIFLOW_NOTIFICATION | `DELIVERY_SERVICE`, `TRACKING_SERVICE`, `NOTIFICATION_SERVICE` |
| `TRACKING_EVENTS_Q` | LOGIFLOW_TRACKING | LOGIFLOW_DRIVER | `DRIVER_SERVICE` |
| `DELIVERY_EVENTS_EQ` | None | LOGIFLOW_DRIVER, LOGIFLOW_TRACKING, LOGIFLOW_NOTIFICATION | `DRIVER_SERVICE`, `TRACKING_SERVICE`, `NOTIFICATION_SERVICE` |
| `DRIVER_EVENTS_EQ` | None | LOGIFLOW_DELIVERY, LOGIFLOW_TRACKING, LOGIFLOW_NOTIFICATION | `DELIVERY_SERVICE`, `TRACKING_SERVICE`, `NOTIFICATION_SERVICE` |
| `TRACKING_EVENTS_EQ` | None | LOGIFLOW_DRIVER | `DRIVER_SERVICE` |

Services receive `EXECUTE` on `DBMS_AQ`, never on `DBMS_AQADM`.
Oracle grants `DEQUEUE` on the whole queue, not per subscriber.

A message stays in the queue until every subscriber has read it. While
`notification-service` is stopped, its messages wait for it.

An exception queue has no subscriber of its own: it is read under the
name of the subscriber that rejected the message. Oracle moves a
message there only if its publisher set `exception_queue`.

### Changing a Queue

The scripts create missing objects and never alter or delete
existing ones. Add a new numbered script for each change to an
existing queue, and call it in `init-schemas.sh`.

## Responsibilities

- Oracle: database storage.
- Oracle Init: users, quotas, privileges and TxEventQ queues.
- Flyway: service-specific schema migrations.

Each microservice owns its schema and its
independent Flyway migration history.
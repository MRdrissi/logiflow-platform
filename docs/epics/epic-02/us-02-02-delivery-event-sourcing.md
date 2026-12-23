# US-02-02 — Delivery Domain and Event Sourcing

## 1. Objective

Implement the delivery business domain of `delivery-service` with Event Sourcing on Oracle. The domain implements the creation and cancellation flows of the client SFD (CLI-03 and CLI-07) and follows the [Delivery Service Contract v2](../../contracts/delivery-service/v2.md).

The Event Store is the source of truth. Commands append immutable events. The current state is rebuilt from the events alone, without any external route or price lookup.

## 2. Domain Model

The `Delivery` aggregate is immutable. Each change produces a new instance.

| Field | Content |
|---|---|
| `id` | Server-generated UUID |
| `clientId` | Authenticated owner (JWT subject) |
| `reference` | Public reference, for example `LF-20270110-0042` |
| `pickup`, `destination` | `DeliveryPoint` |
| `parcel` | `Parcel` |
| `quoteId`, `price` | Confirmed quote and accepted `Money` |
| `status` | `REQUESTED` or `CANCELLED` |
| `cancellation` | `CancellationDetails`, null until cancelled |
| `version` | Aggregate version, starting at 1 |
| `createdAt`, `updatedAt` | Taken from the event envelopes |

Value objects validate their own data:

| Value object | Main rules |
|---|---|
| `DeliveryPoint` | Contact, address, time window and instructions of at most 500 characters |
| `Contact` | Nonblank full name and phone number, kept as entered |
| `Address` | Street, city, ISO country code and WGS84 coordinates supplied together |
| `TimeWindow` | Exactly 30 minutes |
| `Parcel` | Category, description, fragility, positive weight and dimensions |
| `Money` | Currency `MAD`, nonnegative, at most two decimals, normalized to `35.00` |
| `CancellationDetails` | One `CancellationReason`; comment stripped, at most 500 characters, required for `OTHER` |

Both stops require coordinates at creation and replay. The pickup window must allow arrival before the destination window closes.

| Initial state | Command | Event | New state |
|---|---|---|---|
| No delivery | `CreateDelivery` | `DeliveryCreated` | `REQUESTED` |
| `REQUESTED` | `CancelDelivery` | `DeliveryCancelled` | `CANCELLED` |

`CANCELLED` is terminal. Cancellation preserves the reference, the confirmed data and the price.

## 3. Commands and Events

### Confirmed quote

`CreateDelivery` carries the `quoteId` validated on CLI-03. The client never submits the price: it is read from the stored quote. `DeliveryCreated` stores both so that replay restores the accepted price without recalculation.

The handler generates the public reference from the Oracle sequence `DELIVERY_REFERENCE_SEQ` only for a fresh command. A retry keeps the original reference.

### Cancellation reason

`CancelDelivery` carries `CancellationDetails`. Supported reasons follow CLI-07:

`NO_LONGER_NEEDED`, `INCORRECT_INFORMATION`, `CHANGE_OF_PLANS`, `TIMING_NO_LONGER_WORKS`, `OTHER`.

Invalid input raises `InvalidCancellationReasonException` before any database access.

### Schema 2 payloads

Every event has the envelope `eventId`, `deliveryId`, `aggregateVersion`, `eventType`, `eventSchemaVersion`, `occurredAt`, `actorId` and `commandId`.

| Event | Payload |
|---|---|
| `DeliveryCreated` | `clientId`, `reference`, `pickup`, `destination`, `parcel`, `quoteId`, `price` |
| `DeliveryCancelled` | `reason`, `comment` |

```json
{"reason": "OTHER", "comment": "The recipient is unavailable."}
```

### Schema changes in this user story

| Change | Subtask |
|---|---|
| Contacts, geocoded addresses, time windows and parcel details | ST-02-02-08 |
| Reference, quote ID and MAD price in `DeliveryCreated` | ST-02-02-09 |
| Reason and comment in `DeliveryCancelled` | ST-02-02-10 |

Schema 1 payloads of the [archived v1 contract](../../archive/delivery-service/v1.md) are no longer readable.

## 4. Event Store

Flyway migrations are in `backend/delivery-service/src/main/resources/db/migration/`.

| Version | Migration | Content |
|---|---|---|
| V1 | `V1__initialize_delivery_schema.sql` | Checks the dedicated `LOGIFLOW_DELIVERY` schema |
| V2 | `V2__create_delivery_event_store.sql` | `DELIVERY_EVENTS` table |
| V3 | `V3__create_delivery_command_receipts.sql` | `DELIVERY_COMMAND_RECEIPTS` table |
| V4 | `V4__create_delivery_reference_sequence.sql` | `DELIVERY_REFERENCE_SEQ` sequence |

`DELIVERY_EVENTS` stores the payload in an Oracle `JSON` column. Event IDs are unique, and so are the pairs of delivery ID and aggregate version.

`JdbcDeliveryEventStore` uses `JdbcTemplate` and explicit SQL:

- `append` reloads the history, checks the expected version and validates the complete history before inserting.
- `load` reads the events in version order and calls `Delivery.rehydrate`.
- `loadAtVersion` rebuilds a past version to replay an original command result.

`Delivery.rehydrate` requires `DeliveryCreated` first, consecutive versions and unique event IDs.

## 5. Transactions, Idempotency and Concurrency

Each command runs in one `READ_COMMITTED` transaction. The receipt, the event and the result commit or roll back together.

`Idempotency-Key` is scoped to the actor. `CommandFingerprint` hashes the normalized request with SHA-256:

| Command | Fingerprint fields |
|---|---|
| `CreateDelivery` | `quoteId` and all order fields. The server-derived price is excluded. |
| `CancelDelivery` | `deliveryId`, `expectedVersion`, `reason` and `comment` |

| Situation | Result |
|---|---|
| Identical retry | Original result, rebuilt from the stored events |
| Same key, different request | `IdempotencyConflictException` |
| Concurrent identical commands | One event and one receipt |
| Retry after a rolled-back attempt | Processed as a fresh command |

A fresh cancellation checks ownership, then the expected version, then the `REQUESTED` status. A rejected command appends no event and keeps no receipt. The unique version constraint protects concurrent writes.

## 6. Replay Compatibility Strategy

Only schema 2 is supported. Stored events are never rewritten.

- `JdbcDeliveryEventStore` raises `UnsupportedEventSchemaException` before reading the payload of any other schema.
- A history containing one unsupported or incomplete event is rejected entirely. Partial state is never returned.
- `EventSchemaCompatibilityCheck` stops the service at startup if `DELIVERY_EVENTS` contains another schema, as required by contract section 11.
- Older events are not upcast. Schema 1 lacks contacts, time windows, coordinates, the quote and the price, and replay must not recompute them.

Replay is deterministic. It does not depend on the clock, the physical row order or the service instance.

## 7. Automated Tests

Unit tests run without external services:

| Test class | Tests |
|---|---:|
| `AddressTest` | 11 |
| `CancellationDetailsTest` | 10 |
| `CommandFingerprintTest` | 3 |
| `DeliveryPointTest` | 7 |
| `DeliveryTest` | 22 |
| `MoneyTest` | 4 |
| `ParcelTest` | 5 |
| `DeliveryEventSerializerTest` | 7 |
| `DeliveryServiceApplicationTests` | 2 |
| **Total** | **71** |

Oracle integration tests are in `backend/delivery-service/src/test/java/com/logiflow/delivery/integration/`:

| Test class | Scope | Tests |
|---|---|---:|
| `OracleConnectionIT` | Schema isolation | 6 |
| `DeliveryEventStoreSchemaIT` | Constraints and JSON payloads | 7 |
| `JdbcDeliveryEventStoreIT` | Append, load and history validation | 8 |
| `JdbcDeliveryReferenceGeneratorIT` | Reference format and uniqueness | 2 |
| `CreateDeliveryHandlerIT` | Creation, confirmed data and retries | 11 |
| `CancelDeliveryHandlerIT` | Cancellation, reason and conflicts | 12 |
| `DeliveryWriteConsistencyIT` | Rollback and concurrent commands | 6 |
| `DeliveryEventCompatibilityIT` | Schemas, mixed histories, deterministic replay | 9 |
| `DeliveryIdempotencyRecoveryIT` | Divergent key reuse, recovery, duplicates | 5 |
| **Total** | | **66** |

Run the tests from `backend/delivery-service`:

```powershell
.\mvnw test

$env:ORACLE_DELIVERY_PASSWORD = ((Get-Content ..\..\.env |
    Where-Object { $_ -match '^ORACLE_DELIVERY_PASSWORD=' }) -replace '^ORACLE_DELIVERY_PASSWORD=', '')

.\mvnw test "-Dtest=*IT"

Remove-Item Env:ORACLE_DELIVERY_PASSWORD
```

## 8. Validation Results

| Validation | Result |
|---|---|
| Aggregate rules and value objects | PASS |
| Event Store constraints and JSON payloads | PASS |
| Creation with confirmed quote, price and reference | PASS |
| Cancellation with reason and comment | PASS |
| Transaction rollback | PASS |
| Idempotent retries and divergent key reuse | PASS |
| Concurrent commands | PASS |
| Unsupported and mixed histories rejected without rewrite | PASS |
| Deterministic replay after restart | PASS |

## 9. Screenshots

All validation evidence is available in the [screenshots directory](../../screenshots/epic-02/us-02-02/).

Key evidence:

- [Event Store schema tests](../../screenshots/epic-02/us-02-02/01-delivery-event-store-schema-tests.png)
- [Write consistency tests](../../screenshots/epic-02/us-02-02/05-delivery-write-consistency-tests.png)
- [Domain enrichment tests](../../screenshots/epic-02/us-02-02/08-delivery-domain-enrichment-tests.png)
- [Confirmed data integration tests](../../screenshots/epic-02/us-02-02/10-delivery-confirmed-data-integration-tests.png)
- [Cancellation reason integration tests](../../screenshots/epic-02/us-02-02/12-delivery-cancellation-reason-integration-tests.png)
- [Event compatibility tests](../../screenshots/epic-02/us-02-02/13-delivery-event-compatibility-tests.png)
- [Idempotency and recovery tests](../../screenshots/epic-02/us-02-02/14-delivery-idempotency-recovery-tests.png)
- [Full integration tests](../../screenshots/epic-02/us-02-02/15-delivery-event-sourcing-full-integration-tests.png)

## 10. Upgrading a Local Event Store

This procedure is for local development databases only. Never run it on a shared or production database: there, contract section 11 requires stopping the deployment instead.

A local database may contain events written by earlier versions of this branch:

- schema 1 events from the v1 contract;
- schema 2 creations without `reference`, `quoteId` or `price`, written before ST-02-02-09;
- schema 2 cancellations without `reason`, written before ST-02-02-10.

The service refuses to start while such events exist. The cleanup deletes every affected delivery entirely, receipts first, so that no partial history remains.

### Step 1 — Stop the service

From the repository root:

```powershell
docker compose stop delivery-service
```

### Step 2 — Diagnose

```powershell
$password = ((Get-Content .env |
    Where-Object { $_ -match '^ORACLE_DELIVERY_PASSWORD=' }) -replace '^ORACLE_DELIVERY_PASSWORD=', '')

$connect = "connect LOGIFLOW_DELIVERY/`"$password`"@//localhost:1521/FREEPDB1"

$diagnose = @'
SET PAGESIZE 100 LINESIZE 200
COLUMN EVENT_TYPE FORMAT A18
COLUMN STATUS FORMAT A24
SELECT EVENT_TYPE, EVENT_SCHEMA_VERSION, STATUS, COUNT(*) AS EVENTS
FROM (
    SELECT EVENT_TYPE, EVENT_SCHEMA_VERSION,
           CASE
               WHEN EVENT_SCHEMA_VERSION <> 2 THEN 'UNSUPPORTED_SCHEMA'
               WHEN EVENT_TYPE = 'DeliveryCreated'
                    AND NOT (JSON_EXISTS(PAYLOAD, '$.reference')
                         AND JSON_EXISTS(PAYLOAD, '$.quoteId')
                         AND JSON_EXISTS(PAYLOAD, '$.price')) THEN 'INCOMPLETE_CREATION'
               WHEN EVENT_TYPE = 'DeliveryCancelled'
                    AND NOT JSON_EXISTS(PAYLOAD, '$.reason') THEN 'INCOMPLETE_CANCELLATION'
               ELSE 'SUPPORTED'
           END AS STATUS
    FROM DELIVERY_EVENTS
)
GROUP BY EVENT_TYPE, EVENT_SCHEMA_VERSION, STATUS
ORDER BY 1, 2;
EXIT
'@

"$connect`n$diagnose" | docker compose exec -T oracle-db sqlplus -s /nolog
```

If every row shows `SUPPORTED`, or no row is returned, skip to step 4.

### Step 3 — Delete the affected deliveries

```powershell
$cleanup = @'
DELETE FROM DELIVERY_COMMAND_RECEIPTS
WHERE DELIVERY_ID IN (
    SELECT DELIVERY_ID FROM DELIVERY_EVENTS
    WHERE EVENT_SCHEMA_VERSION <> 2
       OR (EVENT_TYPE = 'DeliveryCreated'
           AND NOT (JSON_EXISTS(PAYLOAD, '$.reference')
                AND JSON_EXISTS(PAYLOAD, '$.quoteId')
                AND JSON_EXISTS(PAYLOAD, '$.price')))
       OR (EVENT_TYPE = 'DeliveryCancelled'
           AND NOT JSON_EXISTS(PAYLOAD, '$.reason'))
);

DELETE FROM DELIVERY_EVENTS
WHERE DELIVERY_ID IN (
    SELECT DELIVERY_ID FROM DELIVERY_EVENTS
    WHERE EVENT_SCHEMA_VERSION <> 2
       OR (EVENT_TYPE = 'DeliveryCreated'
           AND NOT (JSON_EXISTS(PAYLOAD, '$.reference')
                AND JSON_EXISTS(PAYLOAD, '$.quoteId')
                AND JSON_EXISTS(PAYLOAD, '$.price')))
       OR (EVENT_TYPE = 'DeliveryCancelled'
           AND NOT JSON_EXISTS(PAYLOAD, '$.reason'))
);

COMMIT;
EXIT
'@

"$connect`n$cleanup" | docker compose exec -T oracle-db sqlplus -s /nolog
```

Run step 2 again. Only `SUPPORTED` rows must remain.

### Step 4 — Rebuild and restart the service

```powershell
docker compose up -d --build --wait delivery-service

Remove-Variable password, connect
```

The startup check confirms that every stored event uses schema 2. Valid deliveries, the Flyway history and the reference sequence are not modified.

## 11. Conclusion

The delivery domain records confirmed CLI-03 orders and CLI-07 cancellations as immutable schema 2 events in Oracle. State is rebuilt deterministically from the Event Store. Commands are idempotent and safe under concurrency, and unsupported histories are rejected without being rewritten.

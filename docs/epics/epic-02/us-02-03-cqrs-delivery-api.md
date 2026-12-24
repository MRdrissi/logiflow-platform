# US-02-03 · Delivery commands, queries and projections

SDA-68 covers SDA-85 through SDA-91. The [v2 contract](../../contracts/delivery-service/v2.md) has full request and response examples for CLI-01 to CLI-05 and CLI-07.

## Read and write boundaries

The Gateway forwards /api/deliveries unchanged. Both layers validate bearer tokens. The service binds ownership to the token subject. Requests use JSON.

| Operation | CLIENT | ADMIN | DRIVER |
| --- | --- | --- | --- |
| POST /api/deliveries/quote | 200 for a feasible route | 403 | 403 |
| POST /api/deliveries | 201 with Location | 403 | 403 |
| GET /api/deliveries | Own page | Global or by client | 403 |
| GET /api/deliveries/{id} | Own detail | Any detail | 403 |
| GET /api/deliveries/{id}/history | Own timeline | Any timeline | 403 |
| POST /api/deliveries/{id}/cancel | Own REQUESTED delivery | 403 | 403 |

Invisible deliveries return 404 even when the caller submits a stale version. A client-supplied clientId filter is rejected with 400. The service returns 401 for a missing bearer token.

### CLI-02 and CLI-03

Send pickup, destination and parcel to the quote endpoint. Submit the same order with the returned quoteId to the collection. Use future UTC windows and the actual ID returned for this order. The following fixture illustrates the confirmation shape.

```json
{
  "quoteId": "09cb28f9-56af-4847-9286-21450964b61a",
  "pickup": {
    "contact": {"fullName": "Amal Test", "phoneNumber": "+212600000001"},
    "address": {"street": "Avenue Mohammed V", "city": "Rabat", "countryCode": "MA", "latitude": 34.016, "longitude": -6.835},
    "timeWindow": {"startAt": "2099-01-11T09:45:00Z", "endAt": "2099-01-11T10:15:00Z"},
    "instructions": "Call before arrival"
  },
  "destination": {
    "contact": {"fullName": "Sami Test", "phoneNumber": "0600000002"},
    "address": {"street": "Avenue Hassan II", "city": "Sale", "countryCode": "MA", "latitude": 34.038, "longitude": -6.807},
    "timeWindow": {"startAt": "2099-01-11T10:45:00Z", "endAt": "2099-01-11T11:15:00Z"}
  },
  "parcel": {"category": "DOCUMENTS", "description": "Documents", "fragile": false, "weightKg": 0.5, "lengthCm": 32, "widthCm": 24, "heightCm": 2}
}
```

Both creation and cancellation require a fresh UUID in Idempotency-Key. Retry an unchanged request with the same key after a timeout. The command receipt is scoped to the actor. Replaying it returns the original aggregate version, including the original Location on creation, even after cancellation. Changed input with the same key returns 409 IDEMPOTENCY_CONFLICT.

A fresh confirmation locks the quote, checks its owner, age, usage, order, tariff and feasibility, then consumes it once. QUOTE_INVALID and QUOTE_MISMATCH require a new quote. Failure leaves no committed event or receipt. The response omits the quote ID.

### CLI-01 and CLI-04

- Home uses GET /api/deliveries?tab=ACTIVE&size=2 and GET /api/deliveries?tab=HISTORY&size=1.
- For a combined filter use GET /api/deliveries?tab=ALL&statuses=REQUESTED&statuses=CANCELLED&search=rabat&page=0&size=20&sort=createdAt,desc
- ACTIVE selects REQUESTED. HISTORY selects CANCELLED. Repeat statuses for a union within the tab. Search matches a literal, case-insensitive substring of reference or either formatted address. Surrounding whitespace is ignored.
- Combine createdFrom and createdTo as inclusive UTC instants. An inverted range returns 400. ADMIN may add clientId. Order by createdAt,desc (default) or createdAt,asc, then ascending ID.
- Page starts at 0. Size defaults to 20 and ranges from 1 to 100. Count and page share the same serializable snapshot and predicates. An out-of-range page retains the filtered totals.

```json
{"content": [], "page": 3, "size": 2, "totalElements": 1, "totalPages": 1}
```

### CLI-05 and CLI-07

Use the displayed detail version when confirming cancellation. OTHER needs a nonblank comment. On VERSION_CONFLICT or INVALID_DELIVERY_STATE, refresh the detail and available actions before trying again.

```json
{"expectedVersion":1,"reason":"OTHER","comment":"The recipient is unavailable."}
```

A cancellation retains the accepted price. The projected timeline returns completed steps in descending version order. It excludes contacts, event payloads and internal command metadata.

```json
{
  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
  "events": [
    {"type":"DeliveryCancelled","status":"CANCELLED","version":2,"occurredAt":"2027-01-10T12:15:00Z"},
    {"type":"DeliveryCreated","status":"REQUESTED","version":1,"occurredAt":"2027-01-10T12:00:00Z"}
  ]
}
```

## Oracle lifecycle

Flyway V6 creates DELIVERY_READ_MODEL. Immutable stop and parcel documents have JSON checks. Owner, reference, searchable addresses, amount in MAD, status, cancellation data, version and time fields are projected separately. Three indexes cover owner, status and chronological access. The two-step timeline uses the creation and update timestamps for this lifecycle. Extend the model before adding additional delivery events.

The event store validates history before insert. Its synchronous projector writes the resulting snapshot on the same transaction and connection as the event, receipt and quote binding. An exception aborts the command. Duplicate or older projected versions cannot overwrite a newer state. Queries never read DELIVERY_EVENTS.

The first startup after V6 backfills an empty projection if events exist. For a manual rebuild, stop writers and isolate the instance from traffic. Start one instance with delivery.projection.rebuild=true and Eureka registration disabled. The runner locks DELIVERY_EVENTS in share mode and the projection exclusively with NOWAIT. It checks event schemas, deletes projected rows transactionally, then processes each stream in aggregate order. On failure Oracle rolls back the projection. No pricing, external routing, quote consumption or event writes occur during replay.

Only event schema 2 is supported by the current contract. Aggregate versions 1 and 2 represent creation and cancellation. Schema 1 and incomplete historical records are rejected, never silently populated with invented prices or addresses. Investigate incompatible data before deploying.

For a controlled local replay after building the current image, stop traffic and use the following commands from the repository root. Stop the one-off process after the replay and successful application startup, then start the regular service.

```powershell
docker compose stop delivery-service
docker compose run --rm --no-deps -e DELIVERY_PROJECTION_REBUILD=true -e EUREKA_CLIENT_ENABLED=false delivery-service
docker compose up -d --no-build --no-deps delivery-service
```

Compare IDs, totalElements, timestamps, prices, cancellation reasons and history before and after the rebuild.

## Verification

From the repository root on Windows, use Java 17 and Docker Desktop. The Oracle check reads the project .env and starts a unique Compose project without host ports. Only temporary test resources are removed. Allow capacity for one extra Oracle instance. A failure keeps SDA-68 open.

```powershell
.\backend\api-gateway\mvnw.cmd -f .\backend\api-gateway\pom.xml test "-Dtest=*Test,*Tests,*IT"
.\backend\delivery-service\mvnw.cmd -f .\backend\delivery-service\pom.xml test "-Dtest=*Test,*Tests,DeliverySecurityIT"
.\tests\delivery\verify-cqrs.ps1
```

DeliveryCqrsTest runs Spring Security, MVC and JDBC on H2 with test-only adaptations for Oracle SQL. DeliveryCqrsIT exercises the same contract and a forced projection failure on Oracle. The isolated stack also runs schema compatibility, write consistency, idempotency recovery and quote tests.

For the live smoke test, build both updated services, configure OPENROUTESERVICE_API_KEY locally and use the running Keycloak and Gateway stack. The script needs port 6062 for PKCE. Authenticate as client1, admin1 and driver1 when prompted. One synthetic cancelled delivery remains in the local application history.

```powershell
docker compose up -d --build --wait api-gateway delivery-service
docker compose stop flutter-web
try {
    python -B .\tests\delivery\test_delivery_cqrs.py
    if ($LASTEXITCODE -ne 0) { throw 'CQRS smoke test failed' }
} finally {
    docker compose start flutter-web
}
```

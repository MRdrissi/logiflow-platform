# US-02-04 — Client delivery management in Flutter

**SDA-69 · EPIC-02 · Documentation SDA-98**

A signed-in client can request a price, review the order, create one delivery,
find it again and cancel it while it is pending. The two business states in
this release are `REQUESTED` and `CANCELLED`. The server owns the price,
reference, status and aggregate version.

| API status | Client label | Where it appears | Available action |
|---|---|---|---|
| `REQUESTED` · v1 | Pending | Active, All and dashboard active deliveries | View details and cancel an eligible delivery |
| `CANCELLED` · v2 | Cancelled | History, All and dashboard recent deliveries | View details, reason and history |

A quote has no delivery status. **Confirmed** in the timeline means the
request was created. It does not imply that a driver accepted it. The newest
event uses the primary colour. After cancellation the older **Confirmed**
event has a green dot because that step was completed.

## 1. Screens and test coverage

The table maps the Client SFD to Flutter tests. These tests use controlled
responses. Section 4 records the separate checks against running services.

| SFD and ticket | Behaviour and states | Flutter tests |
|---|---|---|
| CLI-01 · SDA-113 | Client Dashboard loads active and recent sections independently. Either section can be empty or fail. Retry reloads the failed section. | [Dashboard](../../../mobile/test/features/deliveries/delivery_dashboard_test.dart) · [Controller](../../../mobile/test/features/deliveries/delivery_dashboard_controller_test.dart) |
| CLI-02 · SDA-93 | Pickup, Drop-off and Package retain input while navigating. A refused quote leaves an editable draft. | [Form](../../../mobile/test/features/deliveries/new_delivery_screen_test.dart) |
| CLI-03 · SDA-114 | Review the quote, edit a section or confirm. A successful creation returns the public reference and opens Pending details or Home. | [Review](../../../mobile/test/features/deliveries/review_delivery_screen_test.dart) · [Creation flow](../../../mobile/test/features/deliveries/delivery_creation_flow_test.dart) |
| CLI-04 · SDA-94 | My deliveries supports All, Active and History, search, filters, sorting and pagination. Loading, no matches and a failed page have distinct states. | [List](../../../mobile/test/features/deliveries/my_deliveries_screen_test.dart) · [Filters](../../../mobile/test/features/deliveries/delivery_list_filters_test.dart) · [Paging](../../../mobile/test/features/deliveries/delivery_list_controller_test.dart) |
| CLI-05 · SDA-95 | Details show the route, windows, parcel, MAD price and completed events, newest first. Cancelled deliveries stay readable. | [Details](../../../mobile/test/features/deliveries/delivery_detail_screen_test.dart) · [Timeline](../../../mobile/test/features/deliveries/delivery_timeline_test.dart) |
| CLI-06 · EPIC-05 | Deferred. Live tracking and driver contact are outside EPIC-02. The map in CLI-02 selects addresses. | No CLI-06 acceptance claim |
| CLI-07 · SDA-96 | Pending deliveries can enter the reason form. Confirmation can succeed, fail validation, time out or encounter a concurrent change. | [Entry](../../../mobile/test/features/deliveries/cancellation_entry_test.dart) · [Controller](../../../mobile/test/features/deliveries/delivery_cancellation_controller_test.dart) · [Confirmation and success](../../../mobile/test/features/deliveries/cancellation_confirmation_test.dart) |

### Creation and navigation

1. Enter the pickup and drop-off contacts, addresses and time windows. A time
   of 10:00 represents 09:45–10:15 locally. The pickup window must start in
   the future or at the server's current time. Complete the parcel details.
2. **Calculate price** returns a quote with distance, duration and price in
   MAD. The [v2 contract](../../contracts/delivery-service/v2.md) gives each
   quote a 15-minute lifetime. Editing the draft requires a new quote.
3. Review the updated amount and confirm explicitly. Returning to Package or
   discarding the draft creates no delivery. The success dialog offers
   **View delivery** and **Back to home**. Returning from the new delivery's
   details goes to Home without reopening the form.

![Creation confirmation showing a public reference and the two navigation actions](../../screenshots/epic-02/us-02-04/01-delivery-confirmed.webp)

*CLI-03, 24 December 2026. The confirmation above belongs to
`LF-20261224-0001`. The later API and Oracle checks used a separate delivery.*

### Finding and cancelling a delivery

The list waits 300 ms after typing and searches the public reference or
either address. It trims the search and rejects more than 400 characters.
Status, creation dates and sort order combine with the selected tab. A
relative period includes today and stays fixed across pages until refresh.
The client uses inclusive local calendar dates converted to UTC, starts at
page zero and requests 20 rows per page, newest first by default.

The details screen reads the current version before offering cancellation.
Select one reason. Comments are limited to 500 characters. **Other** requires a
nonblank comment. **Continue** opens the confirmation dialog. **Keep delivery** in that dialog preserves the draft. The same action on the form
returns to details without a write.

Only the final confirmation sends the command. On success the dashboard and
an open list refresh. **View delivery** or Back reloads details and history.
**My deliveries** restores the existing list and filters, or opens All when
the flow started from Home. A cancelled delivery leaves Active.

## 2. Data access and API contract

[SDA-92 repository tests](../../../mobile/test/features/deliveries/delivery_repository_test.dart)
cover request encoding, response validation and error mapping.
[ClientHomeScreen](../../../mobile/lib/features/client/presentation/screens/client_home_screen.dart)
coordinates navigation and refreshes. The controllers call
[DeliveryRepository](../../../mobile/lib/features/deliveries/data/delivery_repository.dart),
which converts JSON to domain objects and checks IDs, versions and required
fields. [DeliveryApiService](../../../mobile/lib/features/deliveries/data/delivery_api_service.dart)
builds the requests. [ApiClient](../../../mobile/lib/core/network/api_client.dart)
uses the existing OIDC session and sends the bearer token through the Gateway.

The local collection URL is `http://localhost:6064/api/deliveries`.
The paths below are relative to that collection. Use the internal UUID for
`{id}` and the public reference for display and search.

| Repository method | HTTP request | Success | Main data |
|---|---|---|---|
| `quote` | `POST /quote` | 200 | Draft in, quote ID, price, distance and duration out |
| `create` | `POST` collection | 201 | Reviewed draft and quote ID in, Pending delivery out |
| `list` | `GET` collection | 200 | Page, size, tab, search, statuses, date limits and sort. Home requests Active size 2 and History size 1. |
| `detail` | `GET /{id}` | 200 | Current delivery, price, version and cancellation details if present |
| `history` | `GET /{id}/history` | 200 | Completed events in descending version order |
| `cancel` | `POST /{id}/cancel` | 200 | Expected version, reason and optional comment in, Cancelled delivery out |

The [command models](../../../mobile/lib/features/deliveries/domain/delivery_requests.dart)
assign a UUID to each creation and cancellation command. Double taps are
blocked during submission. An explicit retry of an unchanged command reuses
its body and `Idempotency-Key`. A corrected command gets a fresh key.
The key belongs to the in-memory command. Recovery across an application
restart was not verified.

## 3. Failure handling

| Condition | Client behaviour |
|---|---|
| Missing token or HTTP 401 | Attempt one renewal. If renewal succeeds, send the same request with the new token. If authentication fails, require sign-in. |
| HTTP 403 or inaccessible delivery | Stop the operation and clear inaccessible data. The API returns 404 for another client's delivery and history. |
| HTTP 422 on quote | Keep the draft. Correct the address, route, time windows or parcel limits before recalculating. |
| HTTP 409 `QUOTE_INVALID` or `QUOTE_MISMATCH` | Obtain another quote and require a new review and explicit confirmation. |
| HTTP 409 `VERSION_CONFLICT` or `INVALID_DELIVERY_STATE` | Reload the server state and available actions. Never submit again automatically with a newer version. |
| Timeout or lost command response | The write may have succeeded. Retry the same command or check the current delivery where available. |
| History fails after a successful detail read | Retry history separately. An inconsistent version requires a fresh detail and history pair. |

## 4. Validation record — SDA-97

Local run on 27 December 2026. The Flutter implementation was at `49a7ffe`.
Commit `d88fb4b` adds the [API and Oracle verifier](../../../tests/mobile/verify_client_deliveries.py).

| Evidence | Scope | Recorded result |
|---|---|---|
| Flutter static analysis | Mobile project | No issues |
| Flutter automated suite | Project-wide count, including unit and widget tests with simulated responses | 257 passed, 2 skipped, 0 failed |
| Flutter Web in Brave | Manual client journey using the local Gateway, Keycloak and Delivery Service | Operator reported success for the creation, search, details, cancellation and error scenarios below |
| Real API reads | Anonymous request, authenticated owner and second client | HTTP 401 without credentials. Owner sees one matching History row and no Active row. Second client sees no match and receives HTTP 404 for both detail and history. |
| Oracle and API consistency | Existing test delivery `LF-20261226-0022` | Cancelled v2, 248 MAD, two events, two receipts and one consumed quote. The price matches the quote. |

The final verifier run passed for one reference after configuring `client2`.
The earlier run skipped cross-client checks. The verifier reads final state.
It cannot prove the number of HTTP attempts, reproduce a concurrent write
or exercise browser navigation.

**Remaining coverage.** SDA-97 names Edge. The recorded browser run used
Brave. Edge remains unverified. Native-device validation is also pending
before final release.

## 5. Reproduce the checks

Use the repository root in PowerShell. Follow the
[Keycloak setup](../../../infra/keycloak/scripts/README.md) for the test
accounts. The local configuration needs the Oracle delivery password and
an OpenRouteService API key for live quotes. Keep all secrets in the ignored
`.env` file. The commands below assume existing Docker images.

```powershell
docker compose up -d --no-build --wait --wait-timeout 300 keycloak api api-gateway delivery-service
docker compose ps
Set-Location .\mobile
flutter pub get --enforce-lockfile
flutter analyze --no-pub
flutter test --no-pub
flutter run -d web-server --web-hostname localhost --web-port 6062 --no-pub
```

Keep port 6062 free before starting Flutter. Open
[the client](http://localhost:6062) in the browser under test. Use synthetic
data. Creation and cancellation persist in the local database.

| Manual scenario | Expected result |
|---|---|
| Sign in as `client1` and refresh Home | The dashboard loads the authenticated summaries. |
| Request a quote for 501 kg, then change to 5 kg with valid addresses, measurements and future windows | The first quote returns 422. The corrected request returns a price without losing the rest of the draft. |
| Edit the review, navigate back, recalculate and double-click confirmation | One delivery is created. Record its reference. |
| Search by address and reference, combine date and status filters and open details | Pending appears in Active and All. The price and route match the reviewed data. |
| Choose Other, try a blank comment, enter a reason and use Keep delivery | Invalid input blocks Continue. Closing the dialog keeps the draft. Confirming moves the delivery to History. |
| Open a second pending test delivery in two tabs. Prepare cancellation in both and confirm each in turn | The first succeeds. The stale command receives 409 and the second tab reloads the cancelled state. |
| In an isolated local stack, stop the delivery service, refresh the list, restore the service and retry | An error is visible during the outage and the list recovers after restart. |

### Read-only evidence for a cancelled delivery

Use a second PowerShell window at the repository root. Both test users need
working credentials for full coverage. If the optional
`KEYCLOAK_TEST_CLIENT2_PASSWORD` has just been configured, synchronize the
local realm with `docker compose run --rm --no-deps keycloak-init`.

```powershell
$reference = Read-Host "Cancelled delivery reference owned by client1"
python -B .\tests\mobile\verify_client_deliveries.py $reference
$LASTEXITCODE
```

Exit code 0 means all selected checks passed. Code 1 indicates a failed
check. Code 2 indicates missing second-client coverage or invalid arguments.
Use a reference from the current database. The example above belongs to the
original validation environment.

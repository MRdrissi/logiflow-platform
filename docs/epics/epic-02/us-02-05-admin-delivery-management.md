# US-02-05 — Admin Delivery Supervision

## 1. Objective

Let an administrator consult the deliveries of all clients: list,
search, filters, details and history (ADM-03-A to ADM-03-C). The
administrator only reads: no action changes a delivery.

The [Delivery Service Contract v2](../../contracts/delivery-service/v2.md)
defines the API. Authentication, sessions and the BFF pattern are
described in [US-01-06](../epic-01/us-01-06-nextjs-admin-authentication.md).

## 2. Page

Everything is on `/dashboard/deliveries`.

| Area | Behavior |
|---|---|
| Search | Reference or address, sent 300 ms after the last keystroke |
| Advanced filters | Status, creation dates and driver, applied together |
| Client | Selecting a client in the table shows only their deliveries |
| Table | Newest first; selecting `Created` reverses the order |
| Driver | Name of the assigned driver, `—` without assignment, `Assigned` until the name is received |
| Pagination | 6, 12 or 18 rows, with direct page entry |
| Details | Side panel: parties, addresses, time windows, parcel, price, cancellation, assigned driver and route |
| Event history | Business events in the panel, newest first |

`REQUESTED` is displayed as `Pending`. Dates and times always use the
Moroccan time zone. On small screens, each row becomes a block.

### Criteria in the URL

The URL holds the criteria, so a view can be reloaded or shared with
another administrator, and closing the panel keeps the list unchanged.

```text
/dashboard/deliveries?search=rabat&statuses=REQUESTED&createdFrom=2026-12-01&page=2
```

Parameters have the names of the API, with three differences:

| Parameter | Page URL | API |
|---|---|---|
| `page` | Starts from 1 | Starts from 0 |
| `createdFrom`, `createdTo` | Local days, both included | UTC instants |
| `delivery` | Delivery opened in the panel | Not sent as a filter |

Invalid statuses, dates, sizes and sort orders are ignored.

## 3. BFF Calls

```mermaid
flowchart LR
    B["Browser"]
    N["Next.js server :6063"]
    G["API Gateway :6064"]
    D["Delivery Service"]
    B -->|HttpOnly session cookie| N
    N -->|Bearer token| G
    G --> D
```

| Function | Gateway request |
|---|---|
| `listDeliveries` | `GET /api/deliveries` |
| `getDelivery` | `GET /api/deliveries/{id}` |
| `getDeliveryHistory` | `GET /api/deliveries/{id}/history` |
| `listDrivers` | `GET /api/drivers`, for the driver filter |
| `getDriverRoute` | `GET /api/drivers/routes/{routeId}`, for the details |

The browser never calls the Gateway and never receives a token. Each
response is validated before use; an unexpected format is an error.

Main files in `admin/src/`:

| File | Role |
|---|---|
| `app/dashboard/deliveries/page.tsx` | Page, loading and error states |
| `components/deliveries/` | Table, filters and details |
| `components/search/` | Search field, filter window and pagination, shared with the drivers |
| `components/ui/side-panel.tsx` | Side panel, shared with the drivers |
| `lib/api/delivery-queries.ts` | Server functions listed above |
| `lib/api/deliveries.ts` | Types, request paths and response validation |
| `lib/deliveries/search-params.ts` | Conversion between the URL and the API filters |
| `lib/deliveries/format.ts` | Labels, dates, prices and addresses |

## 4. Authorization and Errors

Only the `ADMIN` role can open the page. The role is checked by the page
and before each call, then by the Gateway and the Delivery Service.

| Situation | Result |
|---|---|
| Signed out | Sign-in page |
| `CLIENT` or `DRIVER` account | Access denied, no session created |
| Session expired | Sign-in page with an expiration message |
| HTTP 401 | One token renewal and one retry |
| HTTP 400 or 403 | Specific message |
| Unknown delivery or invalid ID | Message in the panel, list still usable |
| History unavailable | Details displayed, message in the history |
| Route or drivers unavailable | Message in the panel or in the filter, the rest stays usable |
| Gateway unreachable | Message with `Try again`, which keeps the criteria |

## 5. Local Development with Mock Data

`admin/mock/` replaces the Gateway with synthetic deliveries, as defined
in the [specs, section 10](../../specs.md#10-mock-data-strategy).
Keycloak is still required. From `admin/`, in two terminals:

```powershell
node --watch-path=mock mock/gateway.mjs
```

```powershell
$env:API_GATEWAY_URL = "http://localhost:6070"
npm run dev
```

## 6. Validation

### Unit tests

```powershell
cd admin
npm test
```

| File in `admin/tests/` | Scope | Tests |
|---|---|---:|
| `deliveries.test.mjs` | Request paths and response validation | 14 |
| `delivery-search-params.test.mjs` | URL criteria, dates and pages | 11 |
| `delivery-format.test.mjs` | Labels, dates, prices and addresses | 9 |
| `gateway-client.test.mjs` | Gateway errors, no token in messages | 7 |
| `delivery-views.test.mjs` | Table, details and filters rendered to HTML, read only | 6 |
| `mock-deliveries.test.mjs` | Mock data follows the contract | 2 |

The CI runs them with lint, type checking and the build.

### Integration test

The [admin integration test](../../../tests/admin/README.md) signs in with
real accounts, creates deliveries for two clients through the API, and
checks the pages rendered by the `admin` container. It runs locally, not
in the CI.

### Results

| Validation | Services | Result | Evidence |
|---|---|---|---|
| Access, list, filters, details, errors: 25 checks | Real | PASS | [06](../../screenshots/epic-02/us-02-05/06-admin-integration-tests.png) |
| Cancelled delivery with its comment and history | Real | PASS | [07](../../screenshots/epic-02/us-02-05/07-admin-real-delivery-details.png) |
| List | Mock | PASS | [03](../../screenshots/epic-02/us-02-05/03-admin-deliveries-list.png) |
| Search, filters and pagination | Mock | PASS | [04](../../screenshots/epic-02/us-02-05/04-admin-deliveries-advanced-filters.png) |
| Details panel | Mock | PASS | [05](../../screenshots/epic-02/us-02-05/05-admin-delivery-details.png) |

## 7. Differences from the Specification

| SFD Admin | Current behavior | Reason |
|---|---|---|
| Independent pickup and drop-off cities | One search on both addresses | Not supported by the API |
| Search by client or courier name | Reference and addresses only. The driver has a filter | Not supported by the API |
| Client name | First 8 characters of the client ID, full ID in the panel | The API returns no name |
| Seven statuses, alerts, delays, live GPS | `Pending`, `Scheduled`, `Picking up` and `Cancelled` only | Not available in contract v2 |
| Names in the event history | Event and time only | The history of the API has no driver |
| Quick filters on the list | `Advanced filters` only | Avoids two controls for the same criteria |
| `Through` | `Created to` | Clearer label |
| 8 rows per page | 6, 12 or 18 | Project choice |

## 8. Limitations

- The driver filter offers the first 100 drivers by last name. A cancelled
  delivery no longer has a driver, so this filter never shows it.
- The address search also matches streets and postal codes. Searching by
  city only requires a change to the API, which was postponed.
- The single retry after a `401` has no automated test.
- Browser interactions, such as the filter window and the panel
  animation, were checked manually.
- The integration test leaves 7 deliveries in the local database at each
  run: the API does not delete them.

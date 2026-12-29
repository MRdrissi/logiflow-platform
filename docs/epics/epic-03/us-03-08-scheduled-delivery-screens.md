# US-03-08 — Scheduled Deliveries for the Client and the Administrator

## 1. Objective

Show the assigned driver and the allowed actions once a delivery is
`Scheduled` (CLI-01, CLI-04, CLI-05, CLI-07 and ADM-03-A to ADM-03-C).

The driver comes from the [automatic assignment](us-03-04-automatic-assignment.md).
The [Delivery Service Contract v2](../../contracts/delivery-service/v2.md) and the
[Driver Service Contract v1](../../contracts/driver-service/v1.md) define the API.

## 2. Client

| Status | `Contact driver` | `Cancel delivery` |
|---|---|---|
| `Pending` | No | Yes |
| `Scheduled` | Yes | Yes |
| `Picking up` | Yes | No |
| `Cancelled` | No | No |

- The client sees the first name, the initial of the last name, the phone
  number and the vehicle. `Contact driver` calls this number.
- `Scheduled` and `Picking up` stay in the `Active` tab.
- The server decides if a cancellation is accepted. When it refuses, the
  application loads the delivery again and shows its new status. After the
  departure, it explains that the delivery can no longer be cancelled.
- The assignment appears when the delivery is opened or refreshed.

## 3. Administrator

| Area | Behavior |
|---|---|
| List | `Driver` column with the full name |
| Advanced filters | `Driver`, `Scheduled` and `Picking up` |
| Details | Name, phone, vehicle, route reference and day |
| Event history | `Driver assigned`, `Assignment updated`, `Pickup started` |

The administrator only reads: no page offers to assign, change or remove a
driver. See the [delivery supervision](../epic-02/us-02-05-admin-delivery-management.md).

## 4. Data

| Data | Source |
|---|---|
| Name, phone, vehicle | `DRIVER_CONTACTS` of the delivery service (V10), copied from the driver events |
| Route reference | `GET /api/drivers/routes/{routeId}`, `ADMIN` only |
| Driver filter | `driverId` parameter of `GET /api/deliveries`, `ADMIN` only |

Events received before V10 are not read again. The contact of a driver then
appears after the next start or end of shift, or the next profile change.

## 5. Validation

### Acceptance criteria

| Criterion | Automated tests |
|---|---|
| Actions of CLI-05 for `Pending` and `Scheduled` | `client_delivery_journey_test.dart`, `delivery_detail_screen_test.dart`, `assigned_driver_card_test.dart` |
| Cancellation accepted in `Scheduled` | `client_delivery_journey_test.dart`, `cancellation_entry_test.dart` |
| Refusal shows the new status | `cancellation_entry_test.dart` |
| Driver in the list and the details | `delivery-views.test.mjs`, `deliveries.test.mjs`, `DeliveryCqrsTest` |
| No assignment action for the administrator | `delivery-views.test.mjs` |
| No regression for `Pending` and `Cancelled` | The same files, and the suites of EPIC-02 |

The Flutter tests are in `mobile/test/features/deliveries/`, and those of the
administration in `admin/tests/`. The CI runs all of them.

### Results

Local run on 29 December 2026.

| Validation | Services | Result |
|---|---|---|
| Delivery Service: 244 tests | H2 and simulated | PASS |
| Driver Service: 185 tests, and 34 security tests | Simulated | PASS |
| Administration: 125 tests, lint and types | Simulated | PASS |
| Full mobile suite: 327 passed, 4 skipped, static analysis | Simulated | PASS |
| Oracle integration tests: Delivery Service 103, Driver Service 60 | Real, temporary database | PASS |
| Complete journey below | Real | TO BE REPORTED by the operator |

### Complete journey

It requires `LOGIFLOW_ASSIGNMENT_ENABLED=true`. The cancellation cannot be
undone.

1. Sign in as the driver and touch `Start shift`.
2. Sign in as a client and create a delivery with a pickup in the city of the depot.
3. Open the delivery: `Scheduled`, the driver and `Contact driver`.
4. Sign in to the administration: the driver is in the list, the filter and
   the details, with the route.
5. Sign in as the client and cancel the delivery.
6. In the administration, the delivery is `Cancelled` and has no driver.

The refusal after the departure cannot be tried with real services: nothing
starts a pickup before EPIC-04.

## 6. Limitations

- The administrator cannot search by driver name. The filter replaces it.
- The history does not name the driver: the API returns the event and its time.
- Tracking and live GPS belong to EPIC-05.

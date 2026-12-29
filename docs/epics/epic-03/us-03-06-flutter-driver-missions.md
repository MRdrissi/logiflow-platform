# US-03-06 — Driver Shift and Missions in Flutter

## 1. Objective

Let a driver manage the shift, receive an assignment, acknowledge it and see
when it was removed (DRV-01 views A and B, DRV-02 views A, B and C).

The [Driver Service Contract v1](../../contracts/driver-service/v1.md)
defines the API. The [driver missions](us-03-05-driver-missions-route.md) and
the [automatic assignment](us-03-04-automatic-assignment.md) provide the data.

## 2. Screens

![Offline, available, new assignment, acknowledged and removed](../../screenshots/epic-03/us-03-06/01-driver-screens.png)

*Rendered by Flutter with simulated data.*

| View | Content | Action |
|---|---|---|
| DRV-01-A, offline | Depot, date, vehicle, capacity, assignments already received | `Start shift` |
| DRV-01-B, available | Same, with the start of the shift | `End shift` |
| DRV-02-A, new assignment | Reference, route, stops, windows, parcel, assignment time | `Acknowledge` |
| DRV-02-B, acknowledged | Same, with the acknowledgement time | `View route` |
| DRV-02-C, removed | Reason, removal time, both removed stops | `View updated route` |

The Home, Route and History bar stays visible. The avatar opens the account.

### Rules

- The server decides every status and time. The application only displays them.
- A `BUSY` driver has no `End shift`. A suspended driver cannot start a shift.
- Closing the application never ends the shift.
- The acknowledgement is recorded once. The delivery stays `Scheduled`, also
  in the administration.
- No deadline applies to the acknowledgement. Reminders belong to EPIC-06.
- A removed mission has no execution action. If its details cannot be read,
  the older data is hidden.

### Refresh

| Data | Read again |
|---|---|
| Home | When opened, on refresh and when the application resumes |
| Open mission | Same, and every 30 seconds until it is removed |

A new assignment therefore appears on Home after a refresh, not by itself.

## 3. Data Access

The application calls the Gateway with the token of the existing OIDC session.
Only the `DRIVER` role opens this space.

| `DriverRepository` | Gateway request |
|---|---|
| `profile` | `GET /api/drivers/me` |
| `startShift`, `endShift` | `POST /api/drivers/me/shift/start`, `/end` |
| `missions`, `mission` | `GET /api/drivers/me/missions`, `/{id}` |
| `acknowledge` | `POST /api/drivers/me/missions/{id}/acknowledge` |
| `currentRoute`, `route` | `GET /api/drivers/me/route`, `/routes/{reference}` |

The route methods are ready for DRV-03. No screen uses them yet.

Main files in `mobile/lib/features/driver/`:

| File | Role |
|---|---|
| `data/driver_repository.dart` | Requests, response validation and typed errors |
| `domain/` | Driver, mission and route |
| `presentation/driver_home_controller.dart` | Shift and assignments of Home |
| `presentation/mission_controller.dart` | Acknowledgement and removal of one mission |
| `presentation/screens/driver_home_screen.dart` | Navigation of the driver space |
| `presentation/widgets/driver_dashboard.dart`, `mission_view.dart` | DRV-01 and DRV-02 |

## 4. Errors

| Situation | Result |
|---|---|
| No network | Message with `Retry`, last known data kept |
| Lost answer to a command | The same command can be sent again safely |
| Expired session | One renewal, then a message to sign in again |
| Account without a driver profile | Message to contact the administrator |
| Shift refused by the server | Reason shown, real status loaded |
| Mission removed before the acknowledgement | View C |
| Unknown mission | Message, no data |

## 5. Validation

### Automated tests

From `mobile/`, `flutter test` runs the whole suite. Those of the driver:

| File in `mobile/test/` | Scope | Tests |
|---|---|---:|
| `features/driver/driver_repository_test.dart` | Requests, validation and errors | 17 |
| `features/driver/driver_home_screen_test.dart` | DRV-01, shift and navigation | 16 |
| `features/driver/mission_view_test.dart` | DRV-02, acknowledgement and removal | 15 |
| `features/driver/driver_journey_test.dart` | Complete journey in one session | 1 |
| `integration/driver_gateway_test.dart` | Real Keycloak, Gateway and Driver Service | 2 |

The first four use simulated responses that follow the contract. The last one
is skipped by default: see the [mobile README](../../../mobile/README.md#5-validation).

### Results

Local run on 29 December 2026.

| Validation | Services | Result |
|---|---|---|
| Static analysis | None | PASS |
| Full mobile suite: 310 passed, 4 skipped | Simulated | PASS |
| Account without a driver profile: typed errors | Real | PASS |
| Start and end of shift in Flutter Web | Real | PASS, reported by the operator |
| Acknowledgement of a mission in Flutter Web | Real | PASS, reported by the operator |
| Profile, two missions (assigned, acknowledged) and their routes, `driver_gateway_test.dart` | Real | PASS, run by the operator |
| Delivery cancelled by the client, seen by the driver after signing in again | Real | PASS, reported by the operator |
| Removal shown within 30 seconds on an open mission | Simulated | PASS, not tried with real services |

### Complete journey

It requires `LOGIFLOW_ASSIGNMENT_ENABLED=true` in `.env`, a driver with a
password and the [application on port 6062](../../../mobile/README.md).
The acknowledgement and the cancellation cannot be undone.

1. Sign in as the driver and touch `Start shift`.
2. Sign in as a client and create a delivery with a pickup in the city of the depot.
3. Sign in as the driver, open the assignment and touch `Acknowledge`.
4. Sign in as the client and cancel the delivery.
5. Sign in as the driver and open the assignment: `Cancelled by the client`.
6. Return to Home and touch `End shift`.

## 6. Differences from the Specification

| SFD Driver | Current behavior | Reason |
|---|---|---|
| `View route` opens DRV-03 | Opens the Route tab, which is a placeholder | DRV-03 belongs to EPIC-04 |
| `Report an incident` opens DRV-06 | Visible but disabled | DRV-06 belongs to EPIC-04 |
| Notification bell | Not displayed | Push notifications belong to EPIC-06 |

## 7. Limitations

- DRV-01-C, the departure and the History tab belong to EPIC-04.
- A removal can take up to 30 seconds to appear on an open mission. Home shows it
  after a refresh only.
- Nothing reminds a driver of a mission that was not acknowledged.
- Only Flutter Web was used. Android and iOS were not tested.

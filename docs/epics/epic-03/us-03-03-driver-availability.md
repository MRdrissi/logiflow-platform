# US-03-03 — Driver Shifts and Availability

## 1. Objective

Let drivers start and end their shift, so that they receive assignments only while they are available. The system sets the busy state itself and publishes every change of availability.

## 2. Architecture

```text
Driver → API Gateway → ShiftController → ShiftHandler ──────────┐
                                                                ├→ AvailabilityChange
Routes (US-03-04), incidents (EPIC-04) → DriverActivityHandler ─┘        ↓
                                              one Oracle transaction in driver-service
                                                lock + DRIVERS + DRIVER_EVENTS_Q
```

| Class | Role |
|---|---|
| `Driver` | Holds the rules of every transition |
| `ShiftHandler` | Start and end of shift, requested by the driver |
| `DriverActivityHandler` | Changes decided by the system, without HTTP route |
| `AvailabilityChange` | Locks the driver, applies the rule, saves and publishes |

Migration `V3__add_driver_shift.sql` adds `SHIFT_STARTED_AT` to `DRIVERS`. A constraint keeps it null if and only if the driver is `OFFLINE`.

## 3. Rules

| Current state | Start shift | End shift | Route starts | Route ends | Becomes unavailable |
|---|---|---|---|---|---|
| `OFFLINE` | `AVAILABLE` | No change | Refused | No change | No change |
| `AVAILABLE` | No change | `OFFLINE` | `BUSY` | No change | `OFFLINE` |
| `BUSY` | No change | Refused | No change | `AVAILABLE` | `OFFLINE` |

- Only the driver, a breakdown or another immobilizing incident ends a shift. Closing the application has no effect.
- Repeating a command is safe: nothing is saved or published, and the first start time is kept.
- The availability does not depend on the account status. A suspended driver cannot start a shift, but can end one.
- When two changes happen at the same time, the first one saved wins. The second one is checked against the new state.
- Each change increases the driver version. An administrator who was editing the driver receives `VERSION_CONFLICT` and reloads the details.

## 4. API

| Method and path | Role | Refusals |
|---|---|---|
| `POST /api/drivers/me/shift/start` | DRIVER | `409 ACCOUNT_SUSPENDED` |
| `POST /api/drivers/me/shift/end` | DRIVER | `409 DRIVER_BUSY` |

Both have no body and return the driver with `availability` and `shiftStartedAt`. The token alone identifies the driver. The details are in the [Driver Service Contract v1](../../contracts/driver-service/v1.md), sections 6.8 and 6.9.

## 5. Published Event

`DriverAvailabilityChanged` is published to `DRIVER_EVENTS_Q` in the transaction that changes the availability. A rollback or a repeated command publishes nothing.

Every driver event carries the complete published state: contact, depot, vehicle, availability and start of shift. A consumer replaces its copy when the received version is greater than its own, so the latest message is always enough. The format is in the [Messaging Contract v1](../../contracts/messaging/v1.md#4-driver-events).

## 6. Decisions

| Question | Decision |
|---|---|
| Where does the assignment read the availability? | Directly in Oracle, under the lock: it will run in `driver-service`. A driver who has just ended the shift cannot be chosen. |
| What happens to future assignments at the end of a shift? | The driver keeps them. A delivery is often assigned the day before. |
| Is there a state for a breakdown? | No. The driver becomes `OFFLINE`, as in ADM-04-B. |
| Can the driver start a new shift after a breakdown? | Yes, until EPIC-04 defines how an incident blocks and releases a driver. |

## 7. Using the Transitions

The code of routes and incidents calls `DriverActivityHandler` inside its own transaction:

| Method | Call it when |
|---|---|
| `routeStarted(driverId)` | The driver asks to leave for a pickup (SDA-185) |
| `routeEnded(driverId)` | The last stop of a route is completed |
| `becameUnavailable(driverId)` | An incident immobilizes the vehicle |

If that transaction is rolled back, the availability and its message are rolled back too. `routeStarted` throws `DriverOfflineException` when the driver is not on shift.

## 8. Common Problems

| Symptom | Cause and action |
|---|---|
| `403` on the shift routes for a driver | The Gateway runs an older version. Run `docker compose up -d --build --wait driver-service api-gateway`. |
| `DRIVER_NOT_FOUND` | The account has no driver profile. This is normal for `driver1`, which exists in Keycloak only. |
| `CK_DRIVERS_SHIFT` violated | `AVAILABILITY` was changed by hand without `SHIFT_STARTED_AT` |

## 9. Automated Tests

| Test class | Scope | Tests | Runs in CI |
|---|---|---:|---|
| `DriverShiftTest` | Start and end rules | 7 | Yes |
| `DriverRouteTest` | Automatic changes | 6 | Yes |
| `ShiftHandlerTest`, `DriverActivityHandlerTest` | Saving and publishing | 7 | Yes |
| `ShiftControllerTest` | API and refusals | 3 | Yes |
| `DriverSecurityIT`, `GatewayAuthorizationIT` | Roles on the shift routes | 5 | Yes |
| `ShiftIT` | Storage and constraint | 2 | No |
| `ShiftConcurrencyIT` | Route start and shift end at the same time | 2 | No |
| `DriverPublicationIT` | Availability messages and rollback | 2 | No |

`DriverSecurityIT`, `GatewayAuthorizationIT` and `DriverPublicationIT` contain other tests: only those of this user story are counted.

The CI pipeline has no Oracle database. Run the last three classes before pushing a change, from the repository root:

```powershell
foreach ($name in 'ORACLE_DELIVERY_PASSWORD', 'ORACLE_DRIVER_PASSWORD') { Set-Item "Env:$name" ((Get-Content .env | Where-Object { $_ -match "^$name=" }) -replace "^$name=", '') }

.\backend\driver-service\mvnw.cmd -f .\backend\driver-service\pom.xml test "-Dtest=ShiftIT,ShiftConcurrencyIT,DriverPublicationIT"

Remove-Item Env:ORACLE_DELIVERY_PASSWORD, Env:ORACLE_DRIVER_PASSWORD
```

The script [test_driver_profile.py](../../../tests/driver/README.md) starts and ends a shift through the Gateway with a real driver account.

## 10. Validation Results

| Validation | Result |
|---|---|
| Shift started and ended through the Gateway | PASS |
| Repeated start keeps the first time | PASS |
| End of shift refused during a route | PASS, automated tests only |
| Only one of two simultaneous changes accepted | PASS |
| One message per change, none after a rollback | PASS |
| No new assignment for an `OFFLINE` driver | PASS, `InsertionDriverSelectionTest` of [US-03-04](us-03-04-automatic-assignment.md) |

## 11. Screenshots

- [Shift through the Gateway](../../screenshots/epic-03/us-03-03/01-driver-shift.png)
- [Oracle tests](../../screenshots/epic-03/us-03-03/02-availability-publication-tests.png)

## 12. Limitations

- A driver becomes `BUSY` with the first departure to a pickup, added in EPIC-04 (SDA-185).
- Parcels on board are not tracked yet. `BUSY` is the only control at the end of a shift: a direct check must be added with parcel collection in EPIC-04.
- The history of shifts is not kept.
- `delivery-service` consumes the driver events only when `LOGIFLOW_ASSIGNMENT_ENABLED=true`.
- The account status is not published, so a consumer cannot know that a driver is suspended.
- A driver who never acknowledges an assignment keeps it. Reminders belong to EPIC-06.

## 13. Conclusion

Drivers control their shift, and the system controls the busy state. Every change is saved and published in one transaction. US-03-04 can now choose drivers from a reliable availability.

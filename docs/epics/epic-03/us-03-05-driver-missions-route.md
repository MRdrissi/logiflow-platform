# US-03-05 — Driver Missions and Route

## 1. Objective

Let drivers read their missions and their route, and acknowledge each mission before leaving for its pickup. A driver never sees the data of another driver.

## 2. Architecture

```text
Driver → API Gateway → MissionController → MissionQueries ──────────→ MISSIONS
                                         → AcknowledgeMissionHandler → one Oracle transaction
                                                                       MISSIONS + DRIVER_EVENTS_Q
                     → RouteController   → RouteQueries ────────────→ ROUTES + ROUTE_STOPS
```

| Class | Role |
|---|---|
| `Mission` | Assignment of one delivery to one driver, and rule for the departure |
| `AcknowledgeMissionHandler` | Saves the acknowledgement and publishes it |
| `Route` | Next stop, progress, remaining distance and parcels on board |
| `MissionQueries`, `RouteQueries` | Find the driver from the token and read only that driver's data |

| Migration | Content |
|---|---|
| `V4__create_missions.sql` | Missions, with at most one current mission per delivery |
| `V5__add_mission_acknowledgement.sql` | Statuses `ASSIGNED` and `ACKNOWLEDGED` |
| `V6__create_routes.sql` | Routes, ordered stops and parcel volume |

## 3. Mission Rules

| Mission status | Meaning | Delivery status |
|---|---|---|
| `ASSIGNED` | Not acknowledged yet | `SCHEDULED` |
| `ACKNOWLEDGED` | Read by the driver | `SCHEDULED` |
| `CANCELLED` | Cancelled by the client before the pickup | `CANCELLED` |
| `REASSIGNED` | Given to another driver | `SCHEDULED`, with a new mission |

- The acknowledgement never changes the delivery.
- Repeating it is safe: the first time is kept and nothing is published.
- It is allowed while the driver is `OFFLINE`.
- A removed mission stays visible with its cause, but can no longer be acknowledged or executed.
- When an acknowledgement and a removal happen at the same time, the first one saved wins.

## 4. Route Rules

- The system fixes the order. The driver only reads it.
- One stop at most is `NEXT`: the first one not completed. It is the only one that can be executed, and no stop is skipped.
- The load contains the parcels picked up and not dropped off.
- The remaining distance is the sum of the planned distances to the stops not completed.
- The version increases with each change of the stops, so the application knows when to refresh.
- The current route is the earliest unfinished one. A route of a past day counts only if it was started, because parcels may still be on board.

## 5. API

| Method and path | Result | Refusals |
|---|---|---|
| `GET /api/drivers/me/missions` | Current missions, and removed ones from today on | |
| `GET /api/drivers/me/missions/{deliveryId}` | One mission | `404 MISSION_NOT_FOUND` |
| `POST /api/drivers/me/missions/{deliveryId}/acknowledge` | Acknowledged mission | `404 MISSION_NOT_FOUND`, `409 MISSION_REMOVED` |
| `GET /api/drivers/me/route` | Current route, otherwise the next one | `404 ROUTE_NOT_FOUND` |
| `GET /api/drivers/me/routes/{reference}` | One route | `404 ROUTE_NOT_FOUND` |

All routes require the `DRIVER` role. The token alone identifies the driver. The mission or route of another driver gives the same `404` as an unknown one. The bodies are in the [Driver Service Contract v1](../../contracts/driver-service/v1.md), sections 6.10 to 6.12.

## 6. Published Event

`DeliveryAcknowledged` is published to `DRIVER_EVENTS_Q` in the transaction that saves the acknowledgement. Its aggregate is the mission, not the driver. The format is in the [Messaging Contract v1](../../contracts/messaging/v1.md#41-deliveryacknowledged).

## 7. Decisions

| Question | Decision |
|---|---|
| How long does the driver have to acknowledge a mission? | No deadline for now. A mission that is not acknowledged blocks the departure. |
| Does the driver accept or refuse a mission? | No. The assignment is immediate, and the driver only acknowledges it (DM-02). |
| Where is the departure refused? | In `Mission.requireReadyForDeparture()`, which EPIC-04 will call. |
| Which day is used? | The local day in `Africa/Casablanca`. |

## 8. Data Expected from US-03-04

| When | US-03-04 writes |
|---|---|
| A delivery is assigned | A mission with the status `ASSIGNED` |
| A mission is removed | `CANCELLED` or `REASSIGNED` with `REMOVED_AT`. The row is kept, its stops are deleted. |
| A route is planned or changed | `ROUTES` and `ROUTE_STOPS`, with a higher `ROUTE_VERSION` |

`DISTANCE_KM` is the distance from the previous stop, or from the depot for the first one. The next migration of `driver-service` is V7.

## 9. Common Problems

| Symptom | Cause and action |
|---|---|
| The mission list is empty and the route gives `ROUTE_NOT_FOUND` | No assignment yet, or `LOGIFLOW_ASSIGNMENT_ENABLED` is not `true` |
| `DRIVER_NOT_FOUND` | The account has no driver profile. This is normal for `driver1`, which exists in Keycloak only. |
| `CK_MISSIONS_STATUS` violated | The status does not match `ACKNOWLEDGED_AT` or `REMOVED_AT` |
| `UQ_MISSIONS_CURRENT` violated | The delivery already has a current mission: remove it first |
| `DeliveryAcknowledged` in the exception queue | The consumer does not accept this type. See the messaging contract, section 4.1. |

## 10. Automated Tests

| Test class | Scope | Tests | Runs in CI |
|---|---|---:|---|
| `MissionTest`, `RouteTest` | Departure, next stop, progress and load | 5 | Yes |
| `AcknowledgeMissionHandlerTest` | Saving, repetition and refusals | 3 | Yes |
| `MissionQueriesTest`, `RouteQueriesTest` | Driver of the token and local day | 5 | Yes |
| `MissionControllerTest`, `RouteControllerTest` | Contract bodies and errors | 8 | Yes |
| `DriverSecurityIT` | Roles on missions and routes | 6 | Yes |
| `MissionIT` | Storage, order and isolation between drivers | 6 | No |
| `AcknowledgeMissionIT` | Message, rollback, isolation and simultaneous changes | 5 | No |
| `RouteIT` | Storage, current route and isolation between drivers | 5 | No |

`DriverSecurityIT` contains other tests: only those of this user story are counted.

The CI pipeline has no Oracle database. Run the last three classes before pushing a change, from the repository root:

```powershell
foreach ($name in 'ORACLE_DELIVERY_PASSWORD', 'ORACLE_DRIVER_PASSWORD') { Set-Item "Env:$name" ((Get-Content .env | Where-Object { $_ -match "^$name=" }) -replace "^$name=", '') }

.\backend\driver-service\mvnw.cmd -f .\backend\driver-service\pom.xml test "-Dtest=MissionIT,AcknowledgeMissionIT,RouteIT"

Remove-Item Env:ORACLE_DELIVERY_PASSWORD, Env:ORACLE_DRIVER_PASSWORD
```

## 11. Validation Results

| Validation | Result |
|---|---|
| A driver reads and acknowledges only their own missions | PASS |
| `CLIENT` and `ADMIN` refused | PASS |
| Acknowledgement saved and published once, delivery unchanged | PASS |
| Removed mission refused | PASS |
| Only one executable stop | PASS |
| Missions and route through the Gateway with real assignments | PASS, see [US-03-06](us-03-06-flutter-driver-missions.md#results) |
| Departure refused without acknowledgement | PASS for the rule, the departure belongs to EPIC-04 |

## 12. Screenshots

- [Missions](../../screenshots/epic-03/us-03-05/01-driver-missions-tests.png)
- [Acknowledgement](../../screenshots/epic-03/us-03-05/02-mission-acknowledgement-tests.png)
- [Route](../../screenshots/epic-03/us-03-05/03-driver-route-tests.png)

## 13. Limitations

- Missions and routes require the automatic assignment of US-03-04 to be enabled.
- The remaining distance does not follow the vehicle: there is no live position before EPIC-05.
- `delivery-service` checks and consumes `DeliveryAcknowledged`, without any effect on the delivery.
- Nothing warns the administrator when a mission is not acknowledged.
- The Driver body still returns an empty activity and load: see the [open point of the EPIC](README.md#answers-to-the-open-questions).

## 14. Conclusion

Drivers can read their missions and their route, and acknowledge each mission. The rules are enforced by the service and by Oracle constraints. US-03-04 only has to write the assignments, and the mobile application can use the contract now.

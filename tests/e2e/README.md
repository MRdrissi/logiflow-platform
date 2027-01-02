# End-to-End Tests

| Script | Purpose | Platform |
|---|---|---|
| `test_assignment_journey.py` | Complete scenario of EPIC-03 | CI, isolated or local |
| `test_messaging_resilience.py` | Restarts, copies of messages, rebuild | CI or isolated only |
| `test_pickup_journey.py` | Departure, code and collection of US-04-01 | CI or isolated only |
| `test_drop_off_journey.py` | Code of the recipient and handover of US-04-02 | CI or isolated only |
| `test_incidents_journey.py` | Incidents, absences, breakdown and returns of US-04-03 | CI or isolated only |

## Assignment journey

Plays the scenario of EPIC-03 with the real services: Keycloak, API Gateway,
Delivery Service, Driver Service, Oracle TxEventQ and Mailpit. No browser is
needed.

| Step | Checks |
|---|---|
| Driver | Created by the administrator, invited, password chosen from the email |
| Shift | Account activated, shift started, then ended |
| Delivery | Quote, creation, repeated creation without effect |
| Assignment | `Scheduled`, contact for the client, mission, route, administrator view |
| Security | A client reads no mission, a driver reads no delivery |
| Acknowledgement | Recorded once, delivery still `Scheduled` |
| Cancellation | Accepted once, mission `CANCELLED`, stops removed, history |

```text
ALL TESTS PASSED: 25/25
```

## Messaging resilience

| Incident | Checks |
|---|---|
| Each service stopped in turn | Creation, acknowledgement and cancellation still work, their messages wait |
| Every waiting message copied twice, with the same ID and with a new ID | One proposal, one assignment, one cancellation |
| Oracle restarted with waiting messages | No message lost, both services reconnect |
| `driver-service` killed during a burst of creations | One mission for each delivery |
| Delivery projection rebuilt | Same list, details and history, no message published |
| End of the test | Both services agree on every delivery, no message set aside |

```text
ALL TESTS PASSED: 26/26
```

This script only stops containers of the project `logiflow-e2e`. It never changes the
local platform.

## Pickup journey

One driver, two deliveries on the same day. The code is read in Mailpit, as the sender would.

| Step | Checks |
|---|---|
| Rank | No departure before the acknowledgement or for a later stop |
| Departure | `Picking up`, cancellation refused |
| Security | A client cannot leave, a client and an administrator cannot use the pickup |
| Arrival | Declared parcel, one SMS for two arrivals, code never returned |
| Code | Wrong code counted, resend too soon, repeated confirmation without effect |
| Collection | `In transit`, parcel on board, next pickup open, history |
| Departure and cancellation at the same time | Only the first one saved is kept, by both services |

```text
ALL TESTS PASSED: 28/28
```

- It leaves a delivery in transit and a driver on the route.
- Run it before the resilience test: after a restart, the Gateway can lose a route for a moment and answer 404.
- Both pickups must be on the current day in Morocco. After 23:48 UTC the script stops
  with a warning, without testing the pickup.

## Drop-off journey

One driver, one delivery, from the collection to the end of the route. The code is read in
Mailpit, as the recipient would.

| Step | Checks |
|---|---|
| Departure and arrival | No departure without the parcel, no arrival before the departure, still `In transit` |
| Security | A client and an administrator cannot confirm |
| Invalid codes | Code of the sender, wrong code, third error, right code once blocked, replaced code |
| Failed exchange | Code accepted without a handover: the delivery stays open, the driver keeps the parcel and cannot end the shift |
| Two confirmations at the same time | Same answer, one event, `Delivered` with the real time |
| Closing | No driver contact any more, cancellation refused, mission completed, shift ended |

```text
ALL TESTS PASSED: 37/37
```

- It takes at least one minute: another code cannot be asked sooner.
- Its driver is free at the end. The pickup must be on the current day in Morocco: after
  23:53 UTC the script stops with a warning, without testing the drop-off.

## Incidents journey

Two drivers, four deliveries. The first driver breaks down with a parcel on board, the second one
takes it over. The codes of the sender are read in Mailpit.

| Step | Checks |
|---|---|
| Reports | Refused before the arrival, before ten minutes, for a client and for an administrator |
| Failure before the collection | Parcel that does not match, then absence: second attempt, then `Failed` by the system |
| Two absences of the recipient | Second attempt, then a return stop with the parcel still on board |
| Return | Wrong code refused, code of the sender required, `Failed` only once the parcel is returned |
| Tracking | Position sent twice kept once, client follows only their delivery, position frozen at the breakdown, resumed after the transfer, ended with the delivery |
| Breakdown | Delivery not started reassigned and still cancellable, parcel on board kept by the first driver |
| Disagreement during the transfer | Recorded, nothing moves |
| Transfer | Meeting point at the last recorded position, receipt refused before the handover and before the acknowledgement of the updated route, one load at a time, delivery resumed |
| Refusal after the transfer | Return by the second driver, without another attempt |
| Supervision | Incidents of the delivery, timelines, access refused to a driver |

```text
ALL TESTS PASSED: 78/78
```

- The script moves the arrivals and the next attempts back in the database, instead of waiting ten
  or thirty minutes. The real delays are checked by the tests of `driver-service`.
- A second attempt must fit in the current day in Morocco: after 21:58 UTC the script stops with a
  warning, without testing the incidents.
- Both drivers are free at the end.

## In the CI

The `End-to-end (assignment)` job starts a new platform on each push to `main`
and `epic/**`, then runs the five scripts. `compose.e2e.yaml` gives it its own project, network and volumes, and
replaces openrouteservice with `routing_provider.py`. No repository secret is needed.

## On an isolated platform

Same platform as the CI, with the passwords of your `.env`. It uses the same ports as
the local platform, which must be stopped. Build the images first if the code changed.

```powershell
docker compose stop
docker compose -p logiflow-e2e -f compose.yaml -f tests/e2e/compose.e2e.yaml up -d --no-build --wait oracle-db keycloak
docker compose -p logiflow-e2e -f compose.yaml -f tests/e2e/compose.e2e.yaml up -d --no-build --wait api-gateway delivery-service driver-service tracking-service
python -B .\tests\e2e\test_assignment_journey.py
python -B .\tests\e2e\test_pickup_journey.py
python -B .\tests\e2e\test_drop_off_journey.py
python -B .\tests\e2e\test_incidents_journey.py
python -B .\tests\e2e\test_messaging_resilience.py
```

Then delete it. Keep `-p logiflow-e2e`: without it, `--volumes` deletes your own data.

```powershell
docker compose -p logiflow-e2e -f compose.yaml -f tests/e2e/compose.e2e.yaml down --volumes
```

## On the local platform

Requires the running services, `LOGIFLOW_ASSIGNMENT_ENABLED=true`,
`OPENROUTESERVICE_API_KEY`, and the passwords of `client1` and `admin1` in `.env`.
Flutter can keep running.

```powershell
python -B .\tests\e2e\test_assignment_journey.py
```

If a password was changed in Keycloak, set `KEYCLOAK_TEST_ADMIN_PASSWORD` or
`KEYCLOAK_TEST_CLIENT_PASSWORD` in the terminal: it replaces the value of `.env`.

- The script uses a depot without any driver on shift or waiting delivery, and stops
  if there is none. Your own data is not changed.
- Each run adds a driver, with its Keycloak account, and a cancelled delivery. The API
  does not delete them.
- After a failure, the script cancels its delivery and ends the shift.

## Not covered

The Flutter and Next.js screens have their own tests.

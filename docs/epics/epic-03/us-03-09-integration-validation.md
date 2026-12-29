# US-03-09 — Integration Validation

## 1. Objective

Confirm that EPIC-03 works as a whole with the real services: creation of a driver,
shift, assignment, acknowledgement and cancellation of a scheduled delivery. No message
is lost or applied twice after an incident.

## 2. End-to-End Tests

Both scripts are in [tests/e2e/](../../../tests/e2e/README.md) and run in the CI.

| Test | Subtask | Checks | Result |
|---|---|---:|---|
| Assignment journey | SDA-172 | 25 | PASS |
| Messaging resilience | SDA-173 | 26 | PASS |

### Acceptance criteria

| Criterion | Evidence | Result |
|---|---|---|
| Driver creation, shift, assignment, acknowledgement and cancellation with the real services | `test_assignment_journey.py` | PASS |
| Messages survive a restart, without a second effect | `test_messaging_resilience.py` | PASS |
| A driver only reads their own missions | `MissionIT`, `RouteIT`, `DriverSecurityIT` | PASS |
| Capacity, time windows and depot respected | `RoutePlannerTest`, `ReferenceScenarioTest`, `AssignmentIT` | PASS |
| The CI passes | [Run of 29 December 2026](https://github.com/MRdrissi/logiflow-platform/actions/runs/52596215876) | PASS |
| Real distances of openrouteservice in a quote and in a route | Local platform, 29 December 2026 | PASS |
| Demonstration played with the screens | | TO BE REPORTED by the operator |
| Review by the second contributor | Reported by the operator, 29 December 2026 | PASS |

## 3. Behavior After an Incident

| Incident | What the users see | What happens |
|---|---|---|
| `driver-service` stopped | The delivery stays `Pending` | `DeliveryCreated` waits in Oracle and is processed at the restart |
| `delivery-service` stopped | The driver can still acknowledge | `DeliveryAcknowledged` waits in Oracle |
| Oracle restarted | Requests fail during the restart | The waiting messages are kept, the services reconnect alone |
| Message received again | Nothing | It is ignored, by its ID or by the version of the delivery |
| Projection lost or wrong | Same data after the [rebuild](../epic-02/us-02-03-cqrs-delivery-api.md) | It is computed again from the events, without any message |

Only the deliveries have a rebuildable projection. The missions and routes are the data
of `driver-service`, not a projection.

## 4. Demonstration

About ten minutes, on the local platform.

### Preparation

1. Set `LOGIFLOW_ASSIGNMENT_ENABLED=true` in `.env`, with `OPENROUTESERVICE_API_KEY`.
2. Start the platform and wait until every service is `healthy`:

   ```powershell
   docker compose up -d --wait
   ```

3. Check that you can sign in to the administration, and end the shift of every driver.
4. Open the [administration](http://localhost:6063), the
   [application](http://localhost:6062) in two separate browser profiles, one for the
   client and one for the driver, and [Mailpit](http://localhost:8025).

### Assignment

| Step | Who | Action | Expected |
|---|---|---|---|
| 1 | Administrator | Create a driver with the Rabat depot | Invitation in Mailpit |
| 2 | Driver | Open the invitation, choose a password, sign in | `Start shift` is available |
| 3 | Driver | `Start shift` | Available |
| 4 | Client | Order a delivery from Rabat to Salé for tomorrow | Price, then `Pending` |
| 5 | Client | Refresh the details | `Scheduled`, with the driver |
| 6 | Driver | Refresh, open the mission, `Acknowledge` | Acknowledged, two stops in the route |
| 7 | Administrator | Open the delivery | Driver, route and history |

### Incident

| Step | Who | Action | Expected |
|---|---|---|---|
| 8 | Presenter | `docker compose stop driver-service` | The service is stopped |
| 9 | Client | Cancel the delivery, then order another one | `Cancelled`, and `Pending` |
| 10 | Presenter | `docker start logiflow-driver-service-1` | The service is `healthy` after about a minute |
| 11 | Client | Refresh the new delivery | `Scheduled`: nothing was lost |
| 12 | Driver | Refresh | First mission removed, one new mission |
| 13 | Client, driver | Cancel the new delivery, `End shift` | No active delivery left |

Show the messages waiting between steps 9 and 10 with the command of
[US-03-01](us-03-01-txeventq-messaging.md#message-states). If a live step fails, show
the last run of the `End-to-end (assignment)` job in the CI.

## 5. Limitations

- The queues and the services share one Oracle database: when it stops, everything stops.
- A message set aside in an exception queue is put back by hand.
- The departure for the pickup, and its refusal, need EPIC-04.

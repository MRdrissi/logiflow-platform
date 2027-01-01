# US-04-03 — Incidents, absences and returns

## ST-04-03-01 — Report of an incident (SDA-194)

```text
Driver → POST /api/drivers/me/incidents → driver-service saves the incident and its operations
       → IncidentReported → delivery-service checks it, no delivery changes
Administrator → GET /api/drivers/incidents
```

The routes and the refusals are in the [driver contract](../../contracts/driver-service/v1.md#617-report-an-incident--drv-06), the event in the [messaging contract](../../contracts/messaging/v1.md#45-incidentreported).

| Choice | Reason |
| --- | --- |
| The incident belongs to `driver-service` | It alone knows the route, the remaining stops and the parcels on board. |
| Seven reasons, each with its scope | The SFD names the breakdown, the absence, the refusal, the parcel that does not match, the failed exchange and `Other`. |
| A breakdown always concerns the whole route | The SFD: it interrupts the route. |
| The server finds the route and the deliveries concerned | The driver cannot link an incident to the delivery of someone else. |
| `parcelOnBoard` is saved with the report | It decides later between a reassignment and a transfer or a return. |
| The report itself decides nothing about the delivery | The SFD: a driver cannot force `Failed`. The system decides, from SDA-195. |
| An `Idempotency-Key`, which becomes the ID of the incident | A lost response must not create a second incident. |
| The description and the position are not published | They may be personal data, and no other service needs them. |

Migration V14 of `driver-service` creates `INCIDENTS`, `INCIDENT_OPERATIONS`, `INCIDENT_STEPS` and the sequence `INCIDENT_NUMBER`.

Deploy `delivery-service` before `driver-service`: an older subscriber rejects `IncidentReported`.

## ST-04-03-02 — Breakdown and automatic reassignment (SDA-195)

```text
Breakdown reported → driver OFFLINE, IncidentReported
  Pickup not started → next attempt (1 min at most) → DeliveryReassignmentProposed → DeliveryReassigned
  Pickup started     → DeliveryInterrupted          → DeliveryReassignmentProposed → DeliveryReassigned
  Parcel on board    → DeliveryInterrupted          → transfer opened → INCOMING mission of the new driver
```

The rules are in the [driver contract](../../contracts/driver-service/v1.md#619-processing-of-a-breakdown--drv-06), the messages in the [messaging contract](../../contracts/messaging/v1.md#46-deliveryreassignmentproposed).

| Choice | Reason |
| --- | --- |
| `delivery-service` decides which deliveries are interrupted | It alone knows whether the parcel was collected at that moment. |
| A pickup not started is not interrupted | The SFD: before the collection, the new assignment is enough. |
| An engaged pickup stays `PICKING_UP` with its new driver | The SFD: the client does not get back the right to cancel. |
| The new driver starts the pickup again, with a new code | The first driver may have used up the errors and the resends. |
| A parcel on board keeps its driver, and the new driver gets an `INCOMING` mission | The SFD: a reassignment alone does not move the load. Both drivers must confirm the transfer. |
| A late arrival is accepted, one hour then four hours at most | INC-014 itself is late: 10:38 for a window that ends at 10:30. The SFD sets no limit. |
| The search lasts until the end of the day of the route | The pickup window is often closed when the breakdown happens. |
| No new shift while a parcel on board waits for its transfer | The SFD: the driver is unavailable and stays responsible for these parcels. |

Migration V15 of `driver-service` adds the status `INCOMING`, the table `TRANSFERS`, which links the incident and both missions, and the delivery and the driver of a step in `INCIDENT_STEPS`. `delivery-service` has no migration.

Update both services together: see the messaging contract, section 4.6. Flutter and the administration must know `DeliveryInterrupted` before the first breakdown.

`BreakdownIT` plays INC-014 against Oracle, inside `driver-service`: Omar breaks down with the parcel, Sara gets the meeting and the drop-off in her route, without any administrator.

## ST-04-03-03 — Absences and attempts (SDA-196)

```text
Arrival → 10 min → absence reported → IncidentReported → DeliveryAttemptFailed (attempt 1 of 2)
  Possible today → new attempt in the route, 30 min later at the earliest
  Second failure, or too late today → the stops leave the route, the delivery stays open
```

The rules are in the [driver contract](../../contracts/driver-service/v1.md#620-processing-of-an-absence--drv-06), the event in the [messaging contract](../../contracts/messaging/v1.md#33-deliveryassigned-and-deliveryreassigned).

| Choice | Reason |
| --- | --- |
| The report is refused before ten minutes | Two reports in a row would let a driver force the failure. After ten minutes, the driver is free to leave. |
| Nothing happens without a report | The SFD: the elapsed time is not a failure. |
| `delivery-service` counts the attempts | Its history is the only one that follows the delivery from one driver to another. |
| The attempt number is in the history of the delivery and in the timeline of the incident | Criterion of the ticket, for the client, the administrator and the driver. |
| The second attempt comes 30 minutes later at the earliest, on the same day | The SFD gives no delay. An immediate attempt would find the same absence, and another day needs a new agreement. |
| The other stops may go first | The driver does not stay idle in front of a closed door. |
| Without another attempt, the stops leave the route | No stop can be skipped: the driver would be blocked. |
| The route stays open | The parcel, or the closure, still has to be handled: SDA-197. |

Migration V16 of `driver-service` adds the attempts to `MISSIONS` and `INCIDENT_STEPS`. `delivery-service` has no migration.

Update the administration and both services together, as for SDA-195: each service now sends what the older version of the other does not handle.

`AbsenceIT` plays both operations against Oracle, inside `driver-service`.

## ST-04-03-04 — Failure and return (SDA-197)

```text
Not collected: second absence → DeliveryAttemptsExhausted → DeliveryFailed, by the system
On board: second absence, or refusal → DeliveryReturnRequired → return stop in the route
  → departure → arrival (SMS to the sender) → code → DeliveryReturned + DeliveryFailed
```

The rules are in the [driver contract](../../contracts/driver-service/v1.md#623-closure-and-return--drv-06), the return routes in the [delivery contract](../../contracts/delivery-service/v2.md#69-return-to-the-sender--drv-06).

| Choice | Reason |
| --- | --- |
| The parcel goes back to its sender, at the pickup address | Open question of the SFD, decided with the product owner. The sender is known, a depot would need its own reception. |
| The return is a stop of the route, without an immediate U-turn | The driver has other parcels. The stop is placed on the way. |
| The proof is an SMS code of the sender | Same proof as the pickup and the drop-off. A driver alone cannot close the delivery. |
| `driver-service` says that no attempt is left, `delivery-service` closes | Only the route knows whether another attempt fits in the day. Only the delivery records its status. |
| A refusal has no second attempt | The recipient has answered. |
| The return has no last attempt | The parcel must not be lost. After two failures, or on the next day, the administration is alerted. |
| The return keeps its own address | After a transfer, the pickup of the new mission is the meeting point, not the sender. |
| No other driver is sought between the last failed attempt and the decision to return | The new driver would get a drop-off instead of a return. |

`delivery-service` has migration V15 (return codes) and `driver-service` migration V19 (return steps and address, `FAILED` missions, `RETURN` stops). Update the administration, Flutter and both services together.

`ReturnIT` plays INC-018 against Oracle inside `driver-service`, `ReturnTransferIT` a return combined with a breakdown and a transfer, and `DropOffHandlerIT` the code of the sender inside `delivery-service`.

## ST-04-03-05 — Tests (SDA-198)

`PARCEL_NOT_COMPLIANT` and `HANDOVER_FAILED` changed nothing until then: the driver stayed blocked at the stop.

| Choice | Reason |
| --- | --- |
| At the drop-off, both plan the return at once, like a refusal | The recipient is there: another visit would change nothing. |
| At the pickup, both are a failed attempt, and the second one closes the delivery | The SFD: a driver cannot force `Failed`. With a closure at the first report, one tap would be enough. As for an absence, a first failure too late in the day leaves no second attempt. |
| Before the arrival and during a transfer, both are only recorded | A disagreement between two drivers must not move the parcel: see [US-04-04](us-04-04-custody-transfer.md). |
| The closure is written on the last incident that led to a decision | A later report without any effect is not its cause. |

There is no migration and no new event or route.

The journey found a fault that no other test could see: the Gateway refused the return routes to the driver with `403`, because SDA-197 opened them in `delivery-service` only. Both now have the same rule (6f928bf), checked by `GatewayAuthorizationIT`. Update the Gateway before the first return.

`test_incidents_journey.py` plays three failures through the Gateway, with both services, Oracle and the SMS of Mailpit. It runs in the CI: see the [end-to-end tests](../../../tests/e2e/README.md#incidents-journey).

| Subject | Evidence |
| --- | --- |
| Reasons, scopes and refusals of a report | `ReportIncidentHandlerTest`, `ReportIncidentIT`, incidents journey |
| Decision of each reason at the pickup, the drop-off and the return point | `AssignmentProposalHandlerTest`, incidents journey |
| Breakdown: reassignment before the collection, transfer after it | `BreakdownIT`, incidents journey |
| Absences: ten minutes, second attempt, end of the attempts | `AbsenceIT`, incidents journey |
| Failure before the collection, by the system only | `DeliveryExecutionTest`, `ReturnIT`, incidents journey |
| INC-018: failure after the collection, with the code of the sender | `ReturnIT`, `DropOffHandlerIT`, incidents journey |
| Return after a breakdown and a transfer | `ReturnTransferIT`, incidents journey |
| Return tried again, delayed returns | `ReturnIT` |
| Client and administrator on the routes of the driver | `DriverSecurityIT`, `GatewayAuthorizationIT`, incidents journey |

The tests ending with `IT` need Oracle and run locally only, except the security tests. The others run in the CI.

### Left for the next tickets

- A parcel on board that no other driver can take over stays interrupted with the first driver: to decide.
- Screens: [US-04-07](us-04-07-flutter-incidents-transfers.md) for the driver, [US-04-08](us-04-08-client-admin-execution.md) for the administrator.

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

### Left for the next tickets

- Confirm the transfer and update both loads: SDA-200. Resume the delivery and tell the client about the delay: SDA-201. Until then, a parcel on board stays interrupted.
- Play the breakdown through the Gateway with both services: SDA-198.
- Check the wait and count the attempts after an absence: SDA-196. For now, the reason is not compared with the progress of the delivery.
- Close a delivery as `Failed` and return the parcel: SDA-197.
- Screens: SDA-212 for the driver, SDA-220 for the administrator.

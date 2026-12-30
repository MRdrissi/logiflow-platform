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
| The report has no effect on the delivery | The SFD: a driver cannot force `Failed`. The next tickets add the decisions of the system. |
| An `Idempotency-Key`, which becomes the ID of the incident | A lost response must not create a second incident. |
| The description and the position are not published | They may be personal data, and no other service needs them. |

Migration V14 of `driver-service` creates `INCIDENTS`, `INCIDENT_OPERATIONS`, `INCIDENT_STEPS` and the sequence `INCIDENT_NUMBER`.

Deploy `delivery-service` before `driver-service`: an older subscriber rejects `IncidentReported`.

### Left for the next tickets

- Interrupt the route after a breakdown and reassign the deliveries: SDA-195.
- Check the wait and count the attempts after an absence: SDA-196. For now, the reason is not compared with the progress of the delivery.
- Close a delivery as `Failed` and return the parcel: SDA-197.
- Screens: SDA-212 for the driver, SDA-220 for the administrator.

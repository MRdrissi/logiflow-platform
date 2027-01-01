# US-04-07 — Incidents, transfers and history in Flutter

## ST-04-07-01 — Report and follow an incident, DRV-06-A and B (SDA-212)

![Report of a breakdown, its processing and the return](../../screenshots/epic-04/us-04-07/01-incident-return.png)

*Rendered by Flutter with simulated data.*

`Report an incident` is now active on Home during a route, on an assignment and on each stop.

| Field | Behavior |
| --- | --- |
| Affected operations | The entire route or one open delivery. The delivery on screen is already chosen. |
| Incident type | Only what can happen there: a breakdown for the route, an absent recipient at a drop-off, an absent sender at a pickup or a return. |
| Details | Required for `Other`, optional otherwise, 1,000 characters at most. |
| Position | Read only when the driver touches `Add my position`. A refusal does not prevent the report. |

`Submit report` stays disabled while the report is not valid: a missing field, an arrival not recorded yet, or less than ten minutes of wait before an absence. The screen shows the time left. The server checks the same [rules](../../contracts/driver-service/v1.md#617-report-an-incident--drv-06) and alone decides.

`Incident details` shows the timeline, newest first, and the parcels still in the care of the driver. It is read every 2 seconds until the system decides, then every 30 seconds. Home keeps a link to the latest incident of the day, and to a breakdown as long as a parcel waits for another driver.

| Choice | Reason |
| --- | --- |
| After a lost answer, the fields are locked and the same report is sent again | It may already be recorded. Another text would create a second incident. |
| The driver chooses to attach the position | It is personal data. Without it, the meeting point of a breakdown is the last executed stop. |
| A report before the arrival is only possible for `Other` | The system would record the others without deciding anything. |
| `View handoff` is shown but disabled | The transfer screens are SDA-214. Until then, the name of the new driver is shown. |

### API change

`GET /api/drivers/me/incidents` lists the own incidents of the driver. Without it, a driver who closes the application after a breakdown could not find the incident again. There is no migration. Deploy `driver-service` before the application.

### New dependency

`geolocator` reads the position on the web, Android and iOS. Both mobile platforms declare the permission, which is asked only after the touch.

## ST-04-07-02 — Return to the sender, DRV-06-C (SDA-213)

`Return required` opens from the incident, the assignment, or a drop-off that the system has just ended. It shows the reason, the attempts, the return point and the parcel still on board. Its only action leads to the return stop.

| Step | Behavior |
| --- | --- |
| View return stop | Only when the return is the next stop. Otherwise, the other stops come first. |
| Start return | Same rule as the other departures. After an absence of the sender, the next attempt has its own time. |
| Arrived at sender | Sends a new code to the sender. |
| Confirm return | The code of the sender gives the parcel back. The system then closes the delivery as `Failed`. |

No button closes a delivery. Without the code, the parcel stays on board and the driver can only report another incident.

| Choice | Reason |
| --- | --- |
| The return stop has its own screens, not drawn in the SFD | `View return stop` must lead somewhere. They share `stop_view.dart` with the pickup and the drop-off. |
| The route shows no time window for a return | Nothing was agreed with the sender. The server only gives the end of the day. |
| `Last wait` shows `At least 10 minutes` | The server refuses a shorter wait and does not keep the exact one. |
| After a transfer, the reason of the return is not shown | The incident belongs to the driver who reported it. |

### Time windows of other lengths

The application only accepted windows of 30 minutes, the rule of a client order. A return lasts until the end of the day and a transfer until the end of the next window, so the whole route was refused. `TimeWindow.ofStop` now reads the window of a stop as the system planned it.

### API change

`GET /api/deliveries/{deliveryId}/return` now gives the `contact` and the `instructions` of the sender until the parcel is given back. After a failed attempt, `code` is null until the next arrival. See the [Delivery Service contract](../../contracts/delivery-service/v2.md#69-return-to-the-sender--drv-06). There is no migration.

## Tests

`flutter test test/features/driver/incident_view_test.dart` covers an invalid report, a breakdown until the receipt, both absences, a lost answer, a refusal, the complete return, the longer time windows and a narrow screen with a large text. In the services, `IncidentControllerTest` and `ReportIncidentIT` cover the list, `DeliveryCqrsContract` and `DropOffHandlerIT` the contact of the return. The [incidents journey](../../../tests/e2e/README.md#incidents-journey) plays the same rules by the API.

## Left for the next tickets

- Transfer between two drivers: SDA-214.
- Updated route to acknowledge: SDA-215.
- History of the driver: DRV-08.

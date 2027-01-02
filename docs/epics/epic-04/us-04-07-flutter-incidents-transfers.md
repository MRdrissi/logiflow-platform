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
| Position | Read only when the driver touches `Add my position`. A refusal does not prevent the report. Removed in [US-05-01](../epic-05/us-05-01-position-tracking.md): the system uses the last recorded position. |

`Submit report` stays disabled while the report is not valid: a missing field, an arrival not recorded yet, or less than ten minutes of wait before an absence. The screen shows the time left. The server checks the same [rules](../../contracts/driver-service/v1.md#617-report-an-incident--drv-06) and alone decides.

`Incident details` shows the timeline, newest first, and the parcels still in the care of the driver. It is read every 2 seconds until the system decides, then every 30 seconds. Home keeps a link to the latest incident of the day, and to a breakdown as long as a parcel waits for another driver.

| Choice | Reason |
| --- | --- |
| After a lost answer, the fields are locked and the same report is sent again | It may already be recorded. Another text would create a second incident. |
| The driver chooses to attach the position | It is personal data. Without it, the meeting point of a breakdown is the last executed stop. |
| A report before the arrival is only possible for `Other` | The system would record the others without deciding anything. |
| `View handoff` appears once a new driver is known | Before that, there is nobody to meet. |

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

## ST-04-07-03 — Transfer between two drivers, DRV-07 (SDA-214)

![Updated route, receipt and resumption of the delivery](../../screenshots/epic-04/us-04-07/02-transfer.png)

*Rendered by Flutter with simulated data.*

The driver who broke down opens `Hand over parcel` with `View handoff`, in the incident. The other driver opens `Receive parcel` from the next stop or the assignment.

| Step | Driver who gives | Driver who receives |
| --- | --- | --- |
| No driver found | Keeps the parcel, no button | No transfer |
| Driver found | `Confirm handover` | `Confirm receipt` is disabled |
| Handover confirmed | Waits, still in charge of the parcel | `Confirm receipt` |
| Receipt confirmed | `Handoff complete` | Waits for the delivery to resume |
| Delivery resumed | | `Delivery resumed`: timeline, delay, new ETA and `View next stop` |

The screen is read every 5 seconds, then every 2 seconds after the receipt.

| Choice | Reason |
| --- | --- |
| The timeline says `Client tracking updated`, not `Client notified` | The client reads the resumption in the tracking. Push notifications are EPIC-06. |
| The delay and the new ETA come from the step `DeliveryResumed` | The client reads the same values. |
| A repeated receipt is sent to know when the delivery resumes | A completed transfer leaves the list. The server records the first receipt only. |

A lost answer is safe: the screen finds the recorded confirmation again. A disagreement is reported with `Report an incident`.

## ST-04-07-04 — Updated route, DRV-03-C (SDA-215)

When the system adds a parcel to receive, Home and Route show `Route updated`, with the time and the cause. Route lists the new stops: where to meet the other driver, and the drop-off `On hold`. No stop can be opened before `Acknowledge update`.

The server applies the rule too. Until the acknowledgement, a departure or a receipt returns `409 ROUTE_UPDATE_NOT_ACKNOWLEDGED`. A stop already started can be finished.

| Choice | Reason |
| --- | --- |
| Only a parcel to receive blocks the route | A new assignment already has its own acknowledgement, and a cancellation only removes stops. |
| The existing route `acknowledge` is used | The mission stays `INCOMING`, and nothing is published: the delivery has not changed. |

Migration V20 of `driver-service` lets an `INCOMING` mission keep the time of its acknowledgement. No data changes. Deploy the service and the application together: an older application cannot acknowledge the update, so its driver would stay blocked.

## ST-04-07-05 — History of the driver, DRV-08 (SDA-216)

![List and details of the history](../../screenshots/epic-04/us-04-07/03-history.png)

*Rendered by Flutter with simulated data.*

The `History` tab lists the deliveries and the routes that have ended, newest first. The reference, the month and the outcome combine, and `Reset filters` removes them. The details show the cities, the steps of this driver, the transfer and the own reports.

- The screen only reads. Back returns to the same list, without any request.
- No street, contact or code is shown: the server does not send them.
- The steps come from `delivery-service`. If they fail, the other details stay readable.

| Choice | Reason |
| --- | --- |
| The history is kept in memory only | It answers the open question of the ticket: nothing is left to purge on the phone after the application is closed or the driver signs out. |
| A route has no details | Its deliveries have their own lines. |
| The period is one of the last 12 months, or all dates | The SFD shows a month. |

## ST-04-07-06 — Validation (SDA-217)

### Scenarios played with the real services

Both scenarios of the SFD were played on 2 January 2027 in the Flutter Web application, with the real Gateway, services, Oracle, Keycloak and SMS of a separate platform. The drivers were test accounts. The pickups, and the drop-off of Sara in INC-014, were done by the API: US-04-06 already covers their screens.

**INC-014, two devices.** Omar and Sara were signed in at the same time, in two isolated browser sessions.

| Step | Omar | Sara |
| --- | --- | --- |
| Breakdown reported | `Route interrupted`, then `View handoff` | `Route updated`, no stop can be opened |
| Update acknowledged | | `Confirm receipt` disabled |
| `Confirm handover` | The parcel stays in the care of Omar | `Confirm receipt` enabled without any action |
| `Confirm receipt` | `Handoff complete` | `Delivery resumed`, then the drop-off |
| History | `Transferred`, with Sara and INC-001 | `Delivered` |

![Omar hands over, Sara receives and the delivery resumes](../../screenshots/epic-04/us-04-07/04-inc-014-two-devices.png)

**INC-018.** Sara found the recipient absent twice, then gave the parcel back to the sender.

| Step | Result |
| --- | --- |
| Report just after the arrival | Refused for ten minutes, with the time left |
| First absence | `Start drop-off` disabled until the next attempt |
| Second absence | `Return required`, 2 of 2 attempts, parcel still on board |
| Code of the sender | `Return complete`, delivery `Failed`, driver available again |
| History | `Failed`, both attempts and both reports, without street, contact or code |

![Return required, return complete and history](../../screenshots/epic-04/us-04-07/05-inc-018-return.png)

The waits of 10 and 30 minutes were shortened in the test database. The rules themselves were not changed.

The references differ from the SFD because the system numbers the incidents. The real delay was zero: `8 min late` is only shown with simulated data.

### Acceptance criteria of US-04-07

| Criterion | Evidence |
| --- | --- |
| `Report an incident` from each screen concerned | `incident_view_test.dart`, `transfer_view_test.dart`, both scenarios |
| A confirmation of transfer requires the parcel in hand | The receipt waits for the handover: `transfer_view_test.dart`, `TransferIT`, INC-014. The application reminds the driver, but cannot check the parcel itself. |
| The updated route must be acknowledged | `transfer_view_test.dart`, `TransferIT`, INC-014 |
| The history is read only, without useless contact details or codes | `history_view_test.dart`, `HistoryIT`, both scenarios |

## Tests

`exception_journey_test.dart` plays INC-014 with two applications side by side, and INC-018 from the first absence to the history. It also checks that each command is sent once and that the history sends none.

`incident_view_test.dart` covers an invalid report, a breakdown until the receipt, both absences, a lost answer, a refusal, the complete return, the longer time windows and a narrow screen with a large text. In the services, `IncidentControllerTest` and `ReportIncidentIT` cover the list, `DeliveryCqrsContract` and `DropOffHandlerIT` the contact of the return. The [incidents journey](../../../tests/e2e/README.md#incidents-journey) plays the same rules by the API.

`transfer_view_test.dart` covers both drivers, a receiver who changes, a lost answer, the updated route and the resumption. `history_view_test.dart` covers the filters, the pages, the details and a failure. In `driver-service`, `TransferIT` and the handler tests cover the blocked receipt and departures.

The Flutter tests run in the CI with a simulated Gateway that follows the contracts. The screens with the real services are checked by hand: the CI plays both scenarios by the API only.

## Known limits

- A parcel that no driver can take over stays with the first driver, and the delivery stays interrupted. The administrator sees it as `Interrupted` in the list. What follows is still to decide.
- A disagreement between two drivers appears in the incidents of the administrator, without an automatic decision.

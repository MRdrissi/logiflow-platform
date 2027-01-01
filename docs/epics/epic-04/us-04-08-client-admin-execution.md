# US-04-08 — Client and admin screens during the execution

The client and the administrator follow a delivery until it is closed. The client application and the administration read the data of [US-04-05](us-04-05-execution-history.md) and never change the execution.

| Status | Shown as | Steps checked for the client | Client actions | Client tab |
| --- | --- | --- | --- | --- |
| `REQUESTED` | Pending | Confirmed | Cancel | Active |
| `SCHEDULED` | Scheduled | Confirmed, Scheduled | Cancel, contact the driver | Active |
| `PICKING_UP` | Picking up | Confirmed, Scheduled | Contact the driver | Active |
| `IN_TRANSIT` | In transit | Confirmed, Scheduled, Picked up | Contact the driver | Active |
| `DELIVERED` | Delivered | All | None | History |
| `FAILED` | Failed | Those found in the history | None | History |
| `CANCELLED` | Cancelled | Those found in the history | None | History |

`Track delivery (coming soon)` is visible but disabled during `Picking up` and `In transit`: the tracking belongs to EPIC-05.

## ST-04-08-01 — Progress and timeline of the client, CLI-01, CLI-04 and CLI-05 (SDA-218)

![Delivery in transit, with its completed steps](../../screenshots/epic-04/us-04-08/01-client-delivery-progress.png)

| Choice | Reason |
| --- | --- |
| Only the completed steps are checked | `Picking up` means that the driver has left, not that the parcel is collected. |
| The server decides the actions with `allowedActions` | The application does not copy the rules. Without this field, it uses the status. |
| An alert replaces the message of the status | `The parcel is on its way` would be wrong after a breakdown. |
| The client does not see the incident | Its comment and its position are not for the client. |

## ST-04-08-02 — Cancellation after the departure, CLI-07 (SDA-219)

![Cancellation refused because the driver has left](../../screenshots/epic-04/us-04-08/02-cancellation-refused.png)

`Cancel delivery` disappears from `Picking up`. If the driver leaves while the client fills in the form, the server [refuses the cancellation](../../contracts/delivery-service/v2.md#65-cancel-delivery--cli-07). The application then reads the delivery again, shows its new status and explains the refusal. It never sends the cancellation a second time by itself.

The explanation is shown only if the new status proves the departure, because an assignment also causes a conflict. In that case, the client can try again.

## ST-04-08-03 — List, filters and details of the administrator, ADM-03-A, B and C (SDA-220)

![Breakdown, transfer and resumption in the administration](../../screenshots/epic-04/us-04-08/03-admin-breakdown-history.png)

| Screen | Content |
| --- | --- |
| List | The alert is under the status: `Interrupted`, `Absence`, `14 min late` or `Return`. |
| Advanced filters | `Operational alerts`: all deliveries by default, all alerts, or only one. |
| Details | Collection and handover times, `ETA` after a resumption, one section for each incident. |
| History | The driver of each step, and the transfer of the parcel between the two drivers. |

| Choice | Reason |
| --- | --- |
| The administration merges the history of `delivery-service` with the incidents of `driver-service` | Only `driver-service` knows the [steps of a transfer](../../contracts/driver-service/v1.md#618-read-the-incidents--adm-02-c-and-adm-03-c). No data is copied between the services. |
| `delayMinutes` in the [list and the details](../../contracts/delivery-service/v2.md#64-get-delivery--cli-05) | The list shows the delay without reading each history. |
| The ETA disappears after another breakdown, an absence or a return | It no longer applies. |
| The history stays readable when the incidents are unavailable | They come from another service. |
| The blue of the status gets darker from `Scheduled` to `Delivered` | The progress is visible in the list. The label always gives the status too. |

There is no migration. Deploy `delivery-service` before the administration: with an older one, the list shows `Delayed` without the minutes.

## ST-04-08-04 — Validation (SDA-221)

![Statuses and delay in the list of the administration](../../screenshots/epic-04/us-04-08/04-admin-delivery-list.png)

| Subject | Evidence |
| --- | --- |
| Client: actions of each status, tracking disabled | `client_delivery_journey_test.dart`, `delivery_actions_test.dart` |
| Client: completed steps and message of each status and alert | `delivery_progress_test.dart` |
| Client: timeline of the execution | `delivery_timeline_test.dart` |
| Client: active and past deliveries on Home | `delivery_dashboard_controller_test.dart` |
| Cancellation refused after the departure, and second attempt after an assignment | `client_delivery_journey_test.dart`, `cancellation_entry_test.dart` |
| Admin: each status in the list, read only | `delivery-views.test.mjs` |
| Admin: sequence of INC-014, ETA, incidents unavailable | `delivery-views.test.mjs`, `incidents.test.mjs` |
| Admin: alert filters | `delivery-search-params.test.mjs`, `deliveries.test.mjs` |
| Delay of the latest resumption | `DeliveryCqrsContract` |

These tests run in the CI with all those of EPIC-02 and EPIC-03, which cover the regressions. `DeliveryCqrsContract` runs there on H2, and on Oracle locally. The refusal and the breakdown were also played with the real services, for the captures above.

### Known limits

- The screens are not refreshed by themselves: the client uses `Refresh delivery`, and the administrator reloads the page.
- The administrator cannot filter by city: the API does not offer it.
- `View live GPS` is not in the administration: it belongs to EPIC-05.

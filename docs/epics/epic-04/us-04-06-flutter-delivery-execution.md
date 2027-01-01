# US-04-06 — Delivery execution in Flutter

## ST-04-06-01 — Stops of the route, DRV-03-A (SDA-207)

![Route with its next stop, and the same route without network](../../screenshots/epic-04/us-04-06/01-route-stops.png)

*Rendered by Flutter with simulated data.*

The Route tab reads the [route of the driver](../../contracts/driver-service/v1.md#612-own-route--drv-01-and-drv-03). The API does not change.

| Rule | Behavior |
| --- | --- |
| Order | The stops keep the order of the server. The application never sorts them. |
| Action | Only the next stop has `View stop`. |
| Times | A completed stop shows its completion time. A stop to come shows its window and its estimate. An estimate that has passed is removed. |
| Route shown | The tab opens the current route, otherwise the next one. `View route` on an assignment opens the route of that assignment. |
| Refresh | When the tab opens, on refresh, when the application resumes and every 30 seconds. |

### Without network

The last synchronized route stays on screen with `You're offline` and the time of the last update. It is read only: no action and no estimate. The next check that succeeds removes the message. A server error shows `Could not refresh` with the same restrictions.

The access token lasts five minutes. When it expires without network, the session now stays open and the next request renews it. Before, an error screen replaced the application. A refused renewal still returns to the login screen. This also applies to the client screens.

The current route is also loaded with Home, so that it is readable even if the network is lost before the tab opens.

### Choices

| Choice | Reason |
| --- | --- |
| The route is kept in memory only | It contains addresses of clients. Nothing is left on the phone after the application is closed, but the route must then be loaded again with the network. |
| An assignment already started shows `In progress` | The details said `Pickup has not started.` until the end of the delivery. |

### Left for the next tickets

- Map and navigation (DRV-03-B): EPIC-05.
- Updated route to acknowledge (DRV-03-C): done in [SDA-215](us-04-07-flutter-incidents-transfers.md).

### Tests

`flutter test test/features/driver/route_view_test.dart` covers the order, the only action, the loss and return of the network, the lost access and the change of route. `test/widget_test.dart` covers the expiry of the token without network.

## ST-04-06-02 — Home during a route, DRV-01-C (SDA-208)

![Home during a route](../../screenshots/epic-04/us-04-06/02-home-route.png)

*Rendered by Flutter with simulated data.*

Once the driver is `Busy`, Home replaces the shift and the vehicle with the route:

- progress, remaining distance and `View route`;
- next stop, with its place, window, estimate and `View stop`;
- number and weight of the parcels on board.

Home and the Route tab read the same route in the application, so they always agree. Home is refreshed every 30 seconds and, without network, follows the same read only rule as the Route tab.

The assignments stay under the route, which the SFD does not show: a driver can receive one during a route and must still acknowledge it.

`Report an incident` is described in [US-04-07](us-04-07-flutter-incidents-transfers.md).

## ST-04-06-03 — Pickup journey, DRV-04 (SDA-209)

![Departure, parcel check and code of the sender](../../screenshots/epic-04/us-04-06/03-pickup.png)

*Rendered by Flutter with simulated data.*

`View stop` opens a pickup whose assignment is acknowledged. A delivery not acknowledged opens the details of the assignment first.

| Step | Behavior |
| --- | --- |
| Details | Place, window, sender, `Call sender`, declared parcel and instructions. |
| Start pickup | The departure is shown only once the system has accepted it. Until then, the screen asks the driver not to leave. If the client cancelled first, the removed assignment is shown. |
| Arrived at pickup | Records the arrival and sends the code to the sender. |
| Check pickup | The driver confirms that the parcel matches before the code is asked. |
| Confirm pickup | Six digits, time left, attempts left and resend. The code is sent only to the server, and the field is emptied after each answer. |
| Pickup complete | New progress and load, then `View next stop` once the route is updated. |

Each step is read again from the server, so the screen can be closed and reopened. Only the check of the parcel is then asked again.

After a lost answer, the code stays in the field and can be sent again: the server collects the parcel once. The time left uses the clock of the phone and is only indicative. The server alone refuses an expired code.

### API change

`GET /api/deliveries/{deliveryId}/pickup` now gives the `contact` and the `instructions` of the sender, and is readable from the assignment instead of the departure. Both fields are null once the parcel is collected. See the [Delivery Service contract](../../contracts/delivery-service/v2.md#67-pickup-by-the-driver--drv-04). There is no migration. Deploy `delivery-service` before the application: an older one refuses the details before the departure.

### Left for the next tickets

- Report of a parcel that does not match, or of an absent sender: [US-04-07](us-04-07-flutter-incidents-transfers.md).

### Tests

`flutter test test/features/driver/pickup_view_test.dart` covers the complete journey, a pending or refused departure, a cancellation saved first, wrong, blocked and expired codes, a lost answer and a lost access. `driver_home_screen_test.dart` covers Home during a route. In `delivery-service`, `DeliveryCqrsTest` and `PickupHandlerIT` cover the contact before the departure, after a reassignment and after the collection.

## ST-04-06-04 — Drop-off journey, DRV-05 (SDA-210)

![Departure, code of the recipient, handover and end of the delivery](../../screenshots/epic-04/us-04-06/04-drop-off.png)

*Rendered by Flutter with simulated data.*

`View stop` opens a drop-off whose parcel is on board.

| Step | Behavior |
| --- | --- |
| Details | Place, window, recipient, `Call recipient`, parcel and instructions. |
| Start drop-off | The departure is shown once the system has recorded it. The delivery stays `In transit`. |
| Arrived at drop-off | Records the arrival and sends a code to the recipient, different from the one of the sender. |
| Verify code | Same rules as the pickup code. An accepted code does not close the delivery. |
| Confirm delivery | The driver confirms once the recipient has the parcel. Otherwise, the delivery stays open and the parcel stays on board. |
| Delivery complete | Time of the verification and of the handover, new progress and load, then `View next stop`. After the last stop, `Your route is complete.` and the driver is `Available` on Home. |

As for the pickup, each step is read again from the server. A verified recipient is not asked for another code when the screen is reopened. After a lost answer, `Retry` shows the handover if it was recorded, and it can otherwise be confirmed again.

### Choices

| Choice | Reason |
| --- | --- |
| A screen between the code and the end, not drawn in the SFD | The SFD requires `Confirm delivery` after the verification, when the parcel has changed hands. |
| DRV-04 and DRV-05 share `stop_view.dart` and `stop_controller.dart` | Same departure, code and progress. Each view keeps only its own steps. |
| A parcel that must go back leaves the drop-off screen | The [return](us-04-07-flutter-incidents-transfers.md#st-04-07-02--return-to-the-sender-drv-06-c-sda-213) replaces it. |

### API change

`GET /api/deliveries/{deliveryId}/drop-off` now gives the `contact` and the `instructions` of the recipient, from the collection to the handover. After a failed attempt, `code` is null until the next arrival. See the [Delivery Service contract](../../contracts/delivery-service/v2.md#68-drop-off-by-the-driver--drv-05). There is no migration. Deploy `delivery-service` before the application: with an older one, the screen works without the recipient.

### Left for the next tickets

- Report of an absent recipient or a refused parcel, and return to the sender: [US-04-07](us-04-07-flutter-incidents-transfers.md).

## ST-04-06-05 — Validation (SDA-211)

| Subject | Evidence |
| --- | --- |
| Complete journey in one session: shift, route, pickup, network loss, drop-off, end of shift | `delivery_execution_journey_test.dart` |
| Order of the stops and only the next one executable | `route_view_test.dart` |
| Last route readable and read only without network, token expired | `route_view_test.dart`, `widget_test.dart` |
| Home during a route: progress, next stop, load | `driver_home_screen_test.dart` |
| Departure shown only once recorded, cancellation saved first | `pickup_view_test.dart`, `drop_off_view_test.dart` |
| Codes: wrong, blocked, expired, resent | `pickup_view_test.dart`, `drop_off_view_test.dart` |
| No handover with the code alone | `drop_off_view_test.dart`, `DeliveryCqrsContract` |
| Lost answer, repeated taps, screen reopened | `pickup_view_test.dart`, `drop_off_view_test.dart` |
| Contact hidden once the stop is done or the access is lost | `pickup_view_test.dart`, `drop_off_view_test.dart`, `DeliveryCqrsContract` |
| Responses and refusals of the API | `driver_repository_test.dart` |
| Narrow screen with a large text | One test for each screen |
| Real services | [Pickup](../../../tests/e2e/README.md#pickup-journey) and [drop-off](../../../tests/e2e/README.md#drop-off-journey) journeys in the CI, by the API |

The Flutter tests run in the CI with a simulated Gateway that follows the contracts. `DeliveryCqrsContract` also runs on Oracle locally, with `PickupHandlerIT` and `DropOffHandlerIT`.

### Known limits

- No push notification before EPIC-06: an open screen reads the server every 30 seconds, and every 2 seconds while a departure or the route is awaited.
- The codes are sent as simulated SMS, readable in Mailpit.
- No map or navigation before EPIC-05.

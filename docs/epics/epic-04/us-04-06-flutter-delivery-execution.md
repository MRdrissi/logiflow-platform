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
| `View stop` opens the details of the assignment | The pickup and drop-off screens come with SDA-209 and SDA-210. |
| An assignment already started shows `In progress` | The details said `Pickup has not started.` until the end of the delivery. |

### Left for the next tickets

- Home during a route: SDA-208.
- Map and navigation (DRV-03-B): EPIC-05.
- Updated route to acknowledge (DRV-03-C): SDA-215.

### Tests

`flutter test test/features/driver/route_view_test.dart` covers the order, the only action, the loss and return of the network, the lost access and the change of route. `test/widget_test.dart` covers the expiry of the token without network.

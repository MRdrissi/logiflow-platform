# US-05-02 — Arrivals, delays and live tracking

`tracking-service` estimates when the driver reaches each stop, warns about the delays and sends the current state to the screens. No screen changes: the maps come in US-05-03 and US-05-04, the notifications in EPIC-06. The rules are in the [Tracking Service Contract v1](../../contracts/tracking-service/v1.md).

## ST-05-02-01 — Estimated arrivals (SDA-235)

![Tests of the arrivals and of the itinerary](../../screenshots/epic-05/us-05-02/01-arrival-tests.png)

| Choice | Reason |
| --- | --- |
| `driver-service` publishes `RouteUpdated` | It is the only one to know the order of the stops, and a service never reads the tables of another one. |
| One request gives the itinerary of all the stops, kept in memory | The arrivals move every 10 seconds without using the quota of openrouteservice. |
| `TravelForecast` is an interface | The prediction of EPIC-07 can replace it. |

## ST-05-02-02 — Forecast delays (SDA-236)

![Tests of the delay alerts](../../screenshots/epic-05/us-05-02/02-delay-alert-tests.png)

An alert is published from 5 minutes, then for each 5 minutes more. It is lifted only when the driver is on time again, so a small change does not repeat it.

## ST-05-02-03 — Signal lost and restored (SDA-237)

![Tests of the lost signal](../../screenshots/epic-05/us-05-02/03-signal-tests.png)

After 1 minute the position is old, after 3 minutes the arrival is removed. Both come back with the next position.

## ST-05-02-04 — Live streams (SDA-238)

![Tests of the streams and of their access](../../screenshots/epic-05/us-05-02/04-stream-tests.png)

| Choice | Reason |
| --- | --- |
| Server-Sent Events | The screens only receive. The Gateway and the JWT are used as they are, without a new dependency. |
| Each event has the whole state | A new connection needs nothing from the previous one. |
| The stream ends with its token | A closed account does not keep an open stream. |

## ST-05-02-05 — Validation (SDA-239)

![Tests of the live tracking on Oracle](../../screenshots/epic-05/us-05-02/05-live-tracking-tests.png)

| Subject | Evidence |
| --- | --- |
| Arrivals, itinerary and new requests | `ArrivalPlannerTest`, `RoadTravelForecastTest` |
| Delays and signal | `DelayAlertsTest`, `LiveTrackingTest` |
| Roles, ownership, reconnection and token | `StreamSecurityIT`, `GatewayAuthorizationIT`, `GatewayRoutingTests` |
| From the events to the forecasts on Oracle | `LiveTrackingIT` |
| Whole scenario through TxEventQ and the Gateway | `test_incidents_journey.py` |

Deploy `delivery-service`, then `tracking-service`, then `driver-service`, with no driver on tour: the older `driver-service` rejects the delay events.

### Known limits

- The phone sends no position before US-05-03: until then, no arrival is announced.
- A route planned before this version is known after its next change.
- The forecasts are in memory: after a restart, they come back within 10 seconds, with a new request to openrouteservice.

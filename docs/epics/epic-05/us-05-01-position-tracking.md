# US-05-01 — Positions of the drivers

`tracking-service` receives the positions of the drivers during their tour, keeps them for a limited time and decides who may see them. No screen changes, except the incident report: the maps and the sending from the phone come in the next stories.

## ST-05-01-01 — Domain and contracts (SDA-230)

![Tests of the messages published for the tracking](../../screenshots/epic-05/us-05-01/01-message-contract-tests.png)

The rules are in the [Tracking Service Contract v1](../../contracts/tracking-service/v1.md).

| Choice | Reason |
| --- | --- |
| The tour comes from the availability `BUSY` | It already starts at the first departure and ends at the last stop. |
| One wrong position does not refuse the batch | A phone without network would otherwise stay blocked. |
| The client sees one position, never the path | The path may reveal the addresses of other clients. |
| `DeliveryCreated` publishes `clientId` | The service can recognize the owner without calling `delivery-service`. |

## ST-05-01-02 — Service in the platform (SDA-231)

![Tracking Service registered in Eureka](../../screenshots/epic-05/us-05-01/02-eureka-tracking-service.png)

New schema `LOGIFLOW_TRACKING`, port 6067, routes `/api/tracking/**` in the Gateway. Add `ORACLE_TRACKING_PASSWORD` to `.env`, then run `docker compose up -d`. `docker compose start` is not enough: it keeps the old containers, without this password.

The third queue needs more space: the storage limit of the messages goes from 1 GB to 4 GB, also for an existing database.

## ST-05-01-03 — Receiving positions (SDA-232)

![Tests of the accepted and refused positions](../../screenshots/epic-05/us-05-01/03-position-tests.png)

Late positions keep their measurement time. Duplicates, impossible places, future times and positions outside the tour are counted or refused one by one.

## ST-05-01-04 — Opening, breakdown, end and deletion (SDA-233)

![Tests of the tracking on Oracle](../../screenshots/epic-05/us-05-01/04-tracking-lifecycle-tests.png)

| Choice | Reason |
| --- | --- |
| The last recorded position is the meeting point | The driver attaches nothing: `Add my position` is removed from the [incident report](../epic-04/us-04-07-flutter-incidents-transfers.md). |
| `tracking-service` publishes it on a new queue | A service never reads the tables of another one. |
| Without any position, the meeting point is the last executed stop | This rule of [US-04-03](../epic-04/us-04-03-incidents-returns.md) is unchanged. |

Deploy the Oracle queues first, then `delivery-service`, `tracking-service`, `driver-service` and the mobile application. An older application still sends the field `position`, which is now refused.

## ST-05-01-05 — Validation (SDA-234)

![Tests of the roles and of the token](../../screenshots/epic-05/us-05-01/05-security-tests.png)

| Subject | Evidence |
| --- | --- |
| Acceptance and refusal of each position | `PositionRecorderTest` |
| Late sending, breakdown, transfer, end and deletion on Oracle | `TrackingIT` |
| Roles and token | `TrackingSecurityIT`, `GatewayAuthorizationIT` |
| Meeting point at the last position | `ReportIncidentIT`, `BreakdownIT` |
| Whole scenario through TxEventQ | `test_incidents_journey.py` |

The CI runs the unit and security tests and the scenario. The tests on Oracle run locally, as for the other services.

### Known limits

- The phone sends no position before US-05-03: until then, the drivers still meet at the last executed stop.
- A position measured in the last seconds before a breakdown may reach `driver-service` after the report. The meeting point is then the previous one.
- Deliveries created before this story can be followed by the administrator only.

# US-04-05 — Execution projections and operation history

Every step of a delivery stays traceable: the client follows it, the administrator sees who made each step, and each driver finds their own part again.

```text
delivery-service: events → projector → DELIVERY_READ_MODEL (status, alert)
                                     → DELIVERY_TIMELINE   (steps, driver in charge)
  client → status, alert, allowed actions, steps
  admin  → the same without actions, plus the driver of each step and the filters
  driver → own steps only
driver-service: missions, routes, incidents, transfers
  driver → own history: outcome, cities, incidents, transfer
```

For example, Omar breaks down and Sara delivers. The administrator reads Omar on the steps until the breakdown, then Sara. Omar finds `TRANSFERRED`, Sara `COMPLETED`.

The routes are in the [delivery contract](../../contracts/delivery-service/v2.md#66-business-history--cli-05) and the [driver contract](../../contracts/driver-service/v1.md#625-own-history--drv-08).

## ST-04-05-01 — Driver of each step and current alert (SDA-203)

| Choice | Reason |
| --- | --- |
| Each step keeps the driver in charge after it | The read model forgets the driver when the delivery closes. |
| One alert, the latest one, only during the execution | It says what to look at now. The timeline keeps the past. |
| `RETURN` is an alert too | The administrator can isolate the parcels that go back. |
| The incidents stay in `driver-service` | One owner for each piece of data, and no copy to keep up to date. |

Migrations of `delivery-service`: V16 adds both values, V17 allows `RETURN`. The rules of each alert are in the [contract](../../contracts/delivery-service/v2.md#10-cqrs).

## ST-04-05-02 — History of the driver (SDA-204)

| Choice | Reason |
| --- | --- |
| Outcome in `driver-service`, steps in `delivery-service` | Each service reads its own data, without a call to the other one. |
| The outcome is the one of the driver, not of the delivery | Omar gave the parcel away, even if Sara delivered it. |
| Only the cities in the history | The SFD: contact details are hidden once they are no longer useful. |
| Streets and coordinates are hidden in the missions and routes from the day after the route | The data stays in the database and is hidden at reading. A delivery still open keeps its addresses. |
| Another driver receives `404` | The delivery must not be revealed. |

## ST-04-05-03 — Reads of the client and the administrator (SDA-205)

| Choice | Reason |
| --- | --- |
| `allowedActions` comes from the server | The screens do not copy the rules. The commands still check them. |
| Always empty for an administrator | The SFD: the administrator only reads. |
| The driver filter finds every delivery the driver was in charge of | The driver profile must open the closed ones too. |
| The client sees the alert, not the incident nor the drivers of the steps | The comment and the position of an incident are not for the client. |

## Rebuild of the projections

The deliveries recorded before V16 have no driver on their steps and no alert. Rebuild once with the [commands of US-02-03](../epic-02/us-02-03-cqrs-delivery-api.md#oracle-lifecycle), and stop the one-off process after `Replayed delivery projections`. Without it, the driver filter and the steps of the driver miss these deliveries.

The rebuild writes no event and publishes no message. The missions and routes are the data themselves and are not rebuilt.

## ST-04-05-04 — Tests (SDA-206)

| Subject | Evidence |
| --- | --- |
| Full replay: same status, alert, steps and drivers after each kind of event | `DeliveryCqrsContract` |
| Outcomes, filters, breakdown and transfer in the history | `HistoryIT`, `HistoryControllerTest` |
| Own steps only | `DeliveryCqrsContract` |
| Addresses hidden after the day of the route | `MissionTest`, `RouteTest`, `MissionQueriesTest`, `RouteQueriesTest` |
| No address or contact in a history | `DeliveryCqrsContract`, `HistoryIT` |
| No code in a read or in a stored event | `DeliveryCqrsContract` |
| Alerts, actions and filters for each role | `DeliveryCqrsContract` |
| Access to the routes | `DriverSecurityIT`, `GatewayAuthorizationIT` |

`DeliveryCqrsContract` runs twice: in the CI on H2 with `DeliveryCqrsTest`, and locally on Oracle with `DeliveryCqrsIT`. `HistoryIT` needs Oracle and runs locally only. The other tests run in the CI.

### Captures

- [Projections](../../screenshots/epic-04/us-04-05/01-execution-projections-tests.png)
- [History of the driver](../../screenshots/epic-04/us-04-05/02-driver-history-tests.png)
- [Reads of the client and the administrator](../../screenshots/epic-04/us-04-05/03-client-admin-api-tests.png)
- [Rebuild and confidentiality](../../screenshots/epic-04/us-04-05/04-rebuild-confidentiality-tests.png)

### Known limits

- A driver who repeats the confirmation of an old transfer still receives the address of the meeting point.
- The own incidents of a driver keep the position they reported.

### Left for the next tickets

- Screens: [SDA-216](us-04-07-flutter-incidents-transfers.md) for the driver, [US-04-08](us-04-08-client-admin-execution.md) for the client and the administrator.
- Rebuild played with the whole platform: SDA-223.

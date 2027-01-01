# EPIC-03 — Driver Assignment and Oracle TxEventQ

Administrators create the drivers, drivers start their shift, and the system
assigns each delivery to one of them in a planned route. The services
exchange their events through Oracle TxEventQ.

## Architecture

```mermaid
flowchart LR
    F["Flutter Web :6062"]
    N["Next.js Admin BFF :6063"]
    G["API Gateway :6064"]
    D["Delivery Service :6065"]
    V["Driver Service :6066"]
    K["Keycloak"]
    R["OpenRouteService"]
    DQ[["DELIVERY_EVENTS_Q"]]
    VQ[["DRIVER_EVENTS_Q"]]

    F -->|Bearer token| G
    N -->|Bearer token| G
    G -->|/api/deliveries/**| D
    G -->|/api/drivers/**| V
    D -->|Delivery events| DQ --> V
    V -->|Driver events, proposals| VQ --> D
    V -->|Accounts, invitations| K
    V -->|Distances and durations| R
```

| Choice | Effect |
|---|---|
| Messages in the business transaction | An event and its message are saved together, or not at all. No Outbox and no external broker. |
| Idempotent consumers | A message received again is ignored, by its ID or by the version of its delivery. |
| Proposal, then confirmation | `driver-service` proposes a driver. Only the Delivery aggregate confirms the assignment, so a cancellation can win. |
| Insertion heuristic | Deterministic. EPIC-07 can replace it behind the same interface. |
| One Oracle schema for each service | No service reads the tables of another one. |

## User Stories

| User story | Documentation |
|---|---|
| US-03-01 | [TxEventQ and reliable messaging](us-03-01-txeventq-messaging.md) |
| US-03-02 | [Driver Service and profiles](us-03-02-driver-service.md) |
| US-03-03 | [Shifts and availability](us-03-03-driver-availability.md) |
| US-03-04 | [Automatic assignment and routes](us-03-04-automatic-assignment.md), [Delivery aggregate](us-03-04-sda-147.md) |
| US-03-05 | [Driver missions and route API](us-03-05-driver-missions-route.md) |
| US-03-06 | [Flutter driver screens](us-03-06-flutter-driver-missions.md) |
| US-03-07 | [Next.js driver management](us-03-07-admin-driver-management.md) |
| US-03-08 | [Scheduled deliveries for the client and the administrator](us-03-08-scheduled-delivery-screens.md) |
| US-03-09 | [Integration validation](us-03-09-integration-validation.md) |

Contracts: [Delivery Service v2](../../contracts/delivery-service/v2.md),
[Driver Service v1](../../contracts/driver-service/v1.md) and
[Messaging v1](../../contracts/messaging/v1.md).

## Screens

| SFD | Screens | Status |
|---|---|---|
| Driver | DRV-01-A and B, DRV-02 | Done |
| Driver | DRV-01-C, DRV-03 | API here, [screens in EPIC-04](../epic-04/us-04-06-flutter-delivery-execution.md) |
| Client | CLI-01, CLI-04, CLI-05, CLI-07 with a scheduled delivery | Done |
| Administrator | ADM-04-B, D, E and G | Done, without the current route, incidents and performance |
| Administrator | ADM-03-A to C with the assigned driver | Done |

## Startup

Follow the [EPIC-01 startup](../epic-01/README.md#startup) and the variables of
[EPIC-02](../epic-02/README.md#startup), with these additional variables in `.env`:

| Variable | Use |
|---|---|
| `ORACLE_DRIVER_PASSWORD` | Oracle schema of the Driver Service, 64 lowercase hexadecimal characters |
| `DRIVER_SERVICE_CLIENT_SECRET` | Keycloak service account, at least 32 letters, digits, `-` or `_` |
| `LOGIFLOW_ASSIGNMENT_ENABLED` | `true` to assign the deliveries. Without it, they stay `Pending`. |

Invitations arrive in the local mailbox, [Mailpit](http://localhost:8025).

## Demonstration

The scenario with its incident is in
[US-03-09](us-03-09-integration-validation.md#4-demonstration).

## Answers to the Open Questions

| Question | Decision | Source |
|---|---|---|
| What happens to future missions at the end of a shift? | The driver keeps them. Only new assignments stop. | US-03-03 |
| How long does a driver have to acknowledge a mission? | No deadline. A mission without acknowledgement blocks its departure. Reminders belong to EPIC-06. | US-03-05, US-03-06 |
| Does a driver accept a mission, as SDA-1 says, or acknowledge it? | Acknowledge only: the assignment is immediate (DM-02). | US-03-05 |
| Can the vehicle change during a route? | No. Nothing can be edited while the driver is `BUSY`. | Driver Service contract, 6.5 |
| When is a delivery without a driver reported or closed? | Reported at once, tried each minute until its pickup window closes, then shown as missed for seven days. Never closed by the system. | US-03-04 |
| When are `activity` and `load` filled in the driver profile? | In EPIC-04: a route only starts, and a parcel is only on board, with the first pickup. | SDA-174 |

## Limitations

- A driver only receives pickups in the city of the depot, and an assigned delivery
  never changes driver to improve the day.
- Nothing starts a pickup before EPIC-04: no driver becomes `BUSY` in practice.
- The screens do not update by themselves, except an open mission, every 30 seconds.
- The administrator filters the deliveries by driver, but cannot search by driver name.
- Nobody is warned when a mission is not acknowledged.
- A message set aside in an exception queue is put back by hand.
- Oracle integration tests of the services run locally. The CI covers the real
  database with the [end-to-end tests](../../../tests/e2e/README.md) only.
- Android and iOS validation is deferred.

## Next: EPIC-04

EPIC-04 executes the route: departure, pickup, drop-off and incidents. It calls
`StartPickup`, `Mission.requireReadyForDeparture()` and `DriverActivityHandler`, which
exist and are tested, but have no route yet.

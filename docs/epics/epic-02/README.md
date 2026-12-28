# EPIC-02 — Delivery Management and Event Sourcing

Clients request, follow and cancel their deliveries in Flutter, and
administrators supervise them in Next.js. Every change is kept as an
event.

## Architecture

```mermaid
flowchart LR
    F["Flutter Web :6062"]
    N["Next.js Admin BFF :6063"]
    G["API Gateway :6064"]
    D["Delivery Service :6065"]
    R["OpenRouteService"]
    ES[("Event Store")]
    RM[("Read model")]

    F -->|Bearer token| G
    N -->|Bearer token| G
    G -->|/api/deliveries/**| D
    D -->|Distance and duration| R
    D -->|Commands| ES
    ES -->|Same transaction| RM
    RM -->|Queries| D
```

| Choice | Effect |
|---|---|
| Event Sourcing | `DeliveryCreated` and `DeliveryCancelled` are never changed. They restore the state of a delivery. |
| CQRS | Lists and details use a separate read model, which can be rebuilt from the events. |
| One Oracle transaction | The event and the read model are saved together, or not at all. |
| Quote before creation | The server sets the price, and checks the quote again when the client confirms. |
| Idempotency key | Repeating a command never creates a second delivery. |

Keycloak, Eureka and the Backend API are described in
[EPIC-01](../epic-01/README.md).

## User Stories

| User story | Documentation |
|---|---|
| US-02-01 | [Delivery Service foundation](us-02-01-delivery-service-foundation.md) |
| US-02-02 | [Domain and Event Sourcing](us-02-02-delivery-event-sourcing.md) |
| US-02-03 | [CQRS and delivery API](us-02-03-cqrs-delivery-api.md) |
| US-02-04 | [Flutter delivery management](us-02-04-flutter-delivery-management.md) |
| US-02-05 | [Next.js delivery supervision](us-02-05-admin-delivery-management.md) |
| US-02-06 | [Integration validation](us-02-06-integration-validation.md) |
| US-02-07 | [Quote, price and feasibility](us-02-07-delivery-quotation.md) |

The API is defined by the
[Delivery Service Contract v2](../../contracts/delivery-service/v2.md).

## Screens

| Client SFD | Screen | Status |
|---|---|---|
| CLI-01 | Home | Done |
| CLI-02 | Order and quote | Done |
| CLI-03 | Review and confirmation | Done |
| CLI-04 | My deliveries | Done |
| CLI-05 | Details and history | Done |
| CLI-06 | Live tracking | EPIC-05 |
| CLI-07 | Cancellation | Done |

The administration covers ADM-03-A to ADM-03-C, in read-only mode.

## Startup

Follow the [EPIC-01 startup](../epic-01/README.md#startup), with these
additional variables in `.env`:

| Variable | Use |
|---|---|
| `ORACLE_DELIVERY_PASSWORD` | Oracle schema of the Delivery Service |
| `OPENROUTESERVICE_API_KEY` | Real quotes |
| `KEYCLOAK_TEST_CLIENT2_PASSWORD` | Second client, for the tests only |

`oracle-init` now creates the Oracle schemas: the manual step of EPIC-01
is no longer needed.

## Demonstration

| Step | Action | Expected result |
|---|---|---|
| 1 | Sign in to `http://localhost:6062` with `client1` | Home shows the active and recent deliveries |
| 2 | Request a quote for a parcel of 501 kg | Refused, the form keeps its values |
| 3 | Change the weight to 5 kg and calculate again | Price in MAD, distance and duration |
| 4 | Confirm with a double click | One delivery, with its reference |
| 5 | Search for this reference in `My deliveries` | The delivery is `Pending` |
| 6 | Sign in to `http://localhost:6063` with `admin1`, then open `Deliveries` | Same reference, price and status |
| 7 | Cancel the delivery in Flutter, with a reason | It moves to `History` |
| 8 | Reload the page of the administrator | `Cancelled`, with the reason and both events |

## Limitations

- A delivery is only `Pending` or `Cancelled`. Assignment and messaging
  belong to EPIC-03, execution to EPIC-04, live tracking to EPIC-05.
- A quote does not mean that a driver is available.
- Quotes need the external route provider. When it is unavailable, no
  delivery can be created.
- Expired quotes are not deleted.
- Oracle and end-to-end tests run locally, not in the CI.
- Android and iOS validation is deferred.

## Next: EPIC-03

EPIC-03 publishes the delivery events to Oracle TxEventQ in the same
transaction, adds the drivers and assigns the deliveries to them.

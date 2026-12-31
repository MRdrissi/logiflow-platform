# US-04-04 — Custody transfer between drivers

A driver breaks down with a parcel on board. Another driver meets them, both confirm the exchange, and the delivery resumes with its delay visible to the client.

```text
Breakdown with the parcel on board (SDA-195) → transfer opened
  Omar  → confirm-handover → nothing moves
  Sara  → confirm-receipt  → both loads change, DeliveryTransferConfirmed
        → delivery-service → DeliveryResumed: Sara is in charge, the client sees the delay
        → driver-service   → resumedAt: Sara may leave for the drop-off
```

The routes and the refusals are in the [driver contract](../../contracts/driver-service/v1.md#621-own-transfers--drv-07), the messages in the [messaging contract](../../contracts/messaging/v1.md#47-deliverytransferconfirmed), the delay in the [delivery contract](../../contracts/delivery-service/v2.md#66-business-history--cli-05).

## ST-04-04-01 — Transfer read by both drivers (SDA-199)

| Choice | Reason |
| --- | --- |
| Being assigned is not holding the parcel | The SFD: a reassignment alone does not move the load. |
| A route of its own, `/me/transfers`, rather than new fields in the mission | Both drivers read the same transfer, each with their role. |
| Only the name and the route of the other driver | Nothing more is needed to recognise them at the meeting. |
| Without a receiver, the sender sees `AWAITING_DRIVER` | The parcel stays with them while the search goes on. |

## ST-04-04-02 — Double confirmation (SDA-200)

| Choice | Reason |
| --- | --- |
| The sender first, then the receiver | Nobody can receive a parcel that was not handed over. |
| The account of each driver is the proof, without an SMS code | Both are signed in. The codes are for the sender and the recipient. |
| Both loads change once, with the receipt, in one transaction | The parcel is always in exactly one load. |
| The mission of the sender becomes `REASSIGNED` | This status already exists for a delivery given to another driver. |
| The handover is cancelled if the receiver breaks down before the receipt | It was given for this receiver only. The sender confirms again for the next one. |

Migration V17 of `driver-service` adds both confirmations to `TRANSFERS`. A constraint refuses a receipt without a handover.

## ST-04-04-03 — Resumption and delay (SDA-201)

| Choice | Reason |
| --- | --- |
| `delivery-service` records the resumption, and the receiver leaves only after it | Its history decides who is in charge of the delivery. |
| The delivery goes back to the step after the collection | The new driver has not left for the drop-off yet. The failed attempts stay counted. |
| The delay is in `DeliveryResumed`, not in an event of its own | Both are known at the same moment. The notifications do not exist yet. |
| The delay starts at the end of the agreed window | This window does not move. |
| A disagreement is reported as `HANDOVER_FAILED` | The reason already exists. The parcel stays with the sender, and nothing resolves it automatically. |
| Without a replacement, the search stops at the end of the day | Rule of SDA-195. The delivery stays interrupted and visible to the administrator. |

Migrations: V18 of `driver-service` (time of the resumption), V14 of `delivery-service` (expected arrival in the timeline).

Deploy in the order of the [messaging contract](../../contracts/messaging/v1.md#47-deliverytransferconfirmed): the administration, `delivery-service`, then `driver-service`.

## ST-04-04-04 — Tests (SDA-202)

| Subject | Evidence |
| --- | --- |
| INC-014: loads, routes and timeline of the incident | `TransferIT` |
| Confirmations out of order | `TransferIT`, `TransferHandlerTest` |
| Repeated confirmations, or two at the same moment | `TransferIT`, `TransferConcurrencyIT` |
| The same message received twice | `TransferIT`, `AssignmentProposalHandlerTest` |
| Another driver, or the wrong role in the transfer | `TransferIT`, `TransferHandlerTest` |
| Administrator or client on the routes of the driver | `DriverSecurityIT` |
| Receiver replaced between both confirmations | `TransferIT` |
| Resumption, and departure refused before it | `DeliveryExecutionTest`, `StartDropOffHandlerTest`, `TransferIT` |
| Delay read by the client and by the administration | `DeliveryCqrsContract`, `deliveries.test.mjs`, `delivery-format.test.mjs` |

`TransferIT` and `TransferConcurrencyIT` need Oracle and run locally only, as the other Oracle tests. The unit tests, `DeliveryCqrsTest` and the security tests run in the CI. Each service is tested alone: no test plays the transfer through the Gateway with both of them.

### Captures

- [Transfer read by both drivers](../../screenshots/epic-04/us-04-04/01-custody-transfer-tests.png)
- [Double confirmation](../../screenshots/epic-04/us-04-04/02-double-confirmation-tests.png)
- [Resumption of the delivery](../../screenshots/epic-04/us-04-04/03-delivery-resumption-tests.png)
- [Access to the transfers](../../screenshots/epic-04/us-04-04/04-transfer-access-tests.png)

### Known limit

If the receiver breaks down just after the receipt, and `delivery-service` reads this breakdown before the receipt, the delivery resumes without a new interruption. This is unlikely, and no test covers it.

### Left for the next tickets

- Play the breakdown and the transfer through the Gateway with both services: SDA-198.
- A parcel without a replacement stays with the first driver, interrupted: SDA-197 returns only the parcels that could not be handed over. What follows is still to decide.
- Screens of the transfer: SDA-214. Flutter must also show `DeliveryResumed` and its delay.

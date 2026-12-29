# US-04-01 — Parcel pickup

## ST-04-01-01 — Execution states and events (SDA-184)

The delivery aggregate now covers the whole execution. The transitions and payloads are in the [delivery contract](../../contracts/delivery-service/v2.md#4-delivery-lifecycle).

| Choice | Reason |
| --- | --- |
| Events and rules only, without a command or route | SDA-185 and the next tickets add each action with its own checks. |
| Events stay in schema 2 | Only new types are added. The stored payloads do not change. |
| An interruption is not a status | The SFD keeps the delivery In transit during an interruption. |
| A collected parcel cannot fail | The SFD requires a confirmed return first. SDA-197 adds it. |
| The driver is cleared from the read model at the end | The SFD ends the contact with the delivery. The events keep the driver. |

Migration V11 of `delivery-service` allows the new statuses in the read model.

### Left for the next tickets

- Read the new statuses and event types in Flutter and the administration before recording them.
- Handle each new event in `driver-service` before `delivery-service` records it.
- Add the verification of the recipient code (SDA-191), the return (SDA-197) and the resumption after an interruption (SDA-201) to the state machine.

## ST-04-01-02 — Departure to the pickup (SDA-185)

```text
Driver → POST start-pickup → driver-service checks and records the request
       → DeliveryPickupRequested → delivery-service → DeliveryPickupStarted
       → driver-service saves the departure
```

The route and the refusals are in the [driver contract](../../contracts/driver-service/v1.md#615-leave-for-a-pickup--drv-04), the message in the [messaging contract](../../contracts/messaging/v1.md#43-deliverypickuprequested).

| Choice | Reason |
| --- | --- |
| `driver-service` receives the request | It alone knows the shift, the acknowledgement and the rank. |
| `delivery-service` decides | The cancellation is saved there. Both changes use the same next version, so the first one saved wins. |
| The refusal has no message of its own | The cancellation or reassignment that won already reaches the driver. |
| The driver becomes `BUSY` with the request | Otherwise the shift could end before the answer. A refusal releases the driver if the route had not started. |
| No departure before the day of the route | The client would lose the right to cancel the day before. The SFD sets no rule; decided by MARWANE on 2026-12-29. |
| A requested pickup keeps its place | A delivery assigned meanwhile cannot pass in front of it. |

Migration V10 of `driver-service` adds `MISSIONS.PICKUP_REQUESTED_AT`.

### Left for the next tickets

- Close the stops when they are completed, and end the route after the last one. Until then, a driver who has left stays `BUSY` and cannot end the shift.
- End the route too when a cancellation removes the last stops of a route already started.

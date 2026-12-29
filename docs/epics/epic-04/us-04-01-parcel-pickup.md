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

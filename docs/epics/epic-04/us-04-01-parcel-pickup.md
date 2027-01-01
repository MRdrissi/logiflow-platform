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

- Close the stops when they are completed, and end the route after the last one: done with SDA-188 and SDA-192.
- End the route too when a cancellation removes the last stops of a route already started: done with SDA-192.

## ST-04-01-03 — One-time codes and SMS (SDA-186)

`OneTimeCodes` in `delivery-service` is the shared component of the pickup and the drop-off. SDA-187 sends the pickup code on arrival, SDA-188 checks it, and SDA-190 and SDA-191 do the same for the recipient.

| Rule | Value | Source |
| --- | --- | --- |
| Format | Six digits, from a secure generator | SFD |
| Validity | 10 minutes | SFD |
| Errors before the code is blocked | 3 | SFD |
| Resends of a code, for one delivery and one purpose | 3, at least 1 minute apart | Confirmed by MARWANE on 2026-12-29, constants of `OneTimeCode` |
| Two codes of the same delivery | Always different | SFD |

| Choice | Reason |
| --- | --- |
| Only a BCrypt hash is stored | Six digits are too few for a fast hash. The value exists only in the SMS. |
| One row per delivery and purpose | A resend replaces it, so the previous code is lost at once. |
| The SMS leaves after the commit | A rolled back command sends nothing. If the SMS fails, the driver asks for another one. |
| A refused code is a result, not an exception | An exception would roll back the error count. |
| The caller owns the transaction | The code is consumed together with the collection. |

Migration V12 of `delivery-service` creates `ONE_TIME_CODES`.

### Read a code during development

The simulated SMS go to the local mailbox, Mailpit: open `http://localhost:8025`. They are never written to the logs. `SMS_SIMULATOR_URL` changes the address of the mailbox. EPIC-06 replaces the simulator with a real provider behind `SmsSender`.

After the last resend is used or blocked, the driver must report an incident (US-04-03).

## ST-04-01-04 — Arrival and parcel check (SDA-187)

```text
Driver → POST /api/deliveries/{id}/pickup/arrival → delivery-service saves the arrival and the code
       → SMS to the sender
       → DeliveryPickupReached → driver-service saves the arrival in the mission
```

The routes and the refusals are in the [delivery contract](../../contracts/delivery-service/v2.md#67-pickup-by-the-driver--drv-04).

| Choice | Reason |
| --- | --- |
| The driver calls `delivery-service` directly | The codes are there. A message would answer late, and the entered code of SDA-188 would travel through a queue. |
| `accountId` is added to the driver events | `delivery-service` must recognize the driver from the token. The field is optional, so the schema version does not change. |
| A repeated arrival sends nothing | A second tap must not replace the code the sender has just received. |
| The response contains the declared parcel | The driver compares the content, the dimensions, the weight and the fragility. |
| The result of the check is not saved | The status does not change, and a parcel that does not match becomes an incident. |

Migrations: V13 of `delivery-service` adds `DRIVER_CONTACTS.ACCOUNT_ID`, V11 of `driver-service` adds `MISSIONS.PICKUP_REACHED_AT`.

`delivery-service` learns the account of a driver with the next event of that driver. A shift start or the first departure of a route is enough.

Flutter and the administration already show the arrival in the history of a delivery.

### Left for the next tickets

- Report a parcel that does not match: SDA-194 creates the incidents. Until then, the driver simply does not collect it.
- Check the code and collect the parcel: SDA-188.
- The driver screens: [SDA-209](us-04-06-flutter-delivery-execution.md).

## ST-04-01-05 — Collection (SDA-188)

```text
Driver → POST /api/deliveries/{id}/pickup/confirmation → delivery-service consumes the code
       → DeliveryCollected, status IN_TRANSIT
       → driver-service completes the pickup stop: load, next stop and route version
```

| Choice | Reason |
| --- | --- |
| A refused code commits its transaction | Otherwise the error would not be counted. |
| The same confirmation can be sent again | A driver whose phone lost the response must not be blocked. Another code after the collection is refused. |
| The code is locked before the delivery is read | Two simultaneous confirmations record one collection. |
| The load is not stored | It is calculated from the completed stops, as in the route planning. |
| The mission has no collection time | The completed stop of the route already has it. |

No migration.

Flutter and the administration now accept `IN_TRANSIT` and `DeliveryCollected`. Deploy them before the first collection, because an older version refuses the whole list when it meets an unknown status.

### Left for the next tickets

- The estimated arrivals are not recalculated when a stop is completed, only when the stops of the route change.
- Leave for the drop-off: SDA-190.
- Close the drop-off and end the route after the last stop: SDA-192.

## ST-04-01-06 — Tests and API documentation (SDA-189)

The order of the requests is in the [delivery contract](../../contracts/delivery-service/v2.md#67-pickup-by-the-driver--drv-04). The new [pickup journey](../../../tests/e2e/README.md#pickup-journey) runs in the CI with the real services.

| Subject | Evidence |
| --- | --- |
| Rank | `RouteTest`, `StartPickupHandlerTest`, pickup journey |
| Departure and cancellation at the same time | `DeliveryWriteConsistencyIT`, `StartPickupIT`, pickup journey |
| Two arrivals or two confirmations at the same time | `PickupHandlerIT` |
| Codes: wrong, expired, blocked, replaced, already used | `OneTimeCodeTest`, `OneTimeCodesTest`, `DeliveryCqrsContract`, pickup journey |
| Roles, and delivery of another driver | `GatewayAuthorizationIT`, `DriverSecurityIT`, `DeliveryCqrsContract`, pickup journey |
| Load and next stop after the collection | `AssignmentIT`, pickup journey |

The driver screens are covered by [US-04-06](us-04-06-flutter-delivery-execution.md).

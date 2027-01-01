# US-04-02 — Drop-off to the recipient

## ST-04-02-01 — Departure and arrival (SDA-190)

```text
Driver → POST start-drop-off → driver-service checks the rank and records the request
       → DeliveryDropOffRequested → delivery-service → DeliveryDropOffStarted
       → driver-service saves the departure
Driver → POST /api/deliveries/{id}/drop-off/arrival → delivery-service saves the arrival and the code
       → SMS to the recipient
       → DeliveryDropOffReached → driver-service saves the arrival
```

The routes and the refusals are in the [driver contract](../../contracts/driver-service/v1.md#616-leave-for-a-drop-off--drv-05) and the [delivery contract](../../contracts/delivery-service/v2.md#68-drop-off-by-the-driver--drv-05).

| Choice | Reason |
| --- | --- |
| The departure goes through `driver-service` | As for the pickup, it alone knows the rank of the stop. |
| The next stop proves that the parcel is on board | A pickup always comes before its drop-off in the route. `delivery-service` also requires the collection. |
| The delivery stays `IN_TRANSIT` | Required by the SFD. The history shows both steps. |
| A requested drop-off keeps its place | A delivery assigned meanwhile cannot pass in front of it. |
| The two codes are always different | `OneTimeCodes` compares a new code with the other one. |

Migration V12 of `driver-service` adds `DROP_OFF_REQUESTED_AT`, `DROP_OFF_STARTED_AT` and `DROP_OFF_REACHED_AT` to `MISSIONS`.

Flutter and the administration already show both steps in the history of a delivery. Deploy them before the first departure to a drop-off, because an older administration rejects an unknown event type.

## ST-04-02-02 — Code of the recipient (SDA-191)

```text
Driver → POST /api/deliveries/{id}/drop-off/verification → delivery-service consumes the code
       → DeliveryRecipientVerified, the delivery stays IN_TRANSIT
```

| Choice | Reason |
| --- | --- |
| A separate event `DeliveryRecipientVerified` | The SFD separates the verification from the handover. The history keeps the time of both. |
| `DeliveryCompleted` now requires the verification | No handover without the code. Nothing had recorded this event yet, so no stored history changes. |
| No new column in `driver-service` | The driver reads `verifiedAt` in the drop-off. The parcel is still on board. |
| Same rules as the pickup code | Six digits, ten minutes, three errors, three resends one minute apart. |

No migration. Deploy `driver-service`, Flutter and the administration before `delivery-service`: they reject an unknown event type.

## ST-04-02-03 — Handover and closing (SDA-192)

```text
Driver → POST /api/deliveries/{id}/drop-off/confirmation → delivery-service closes the delivery
       → DeliveryCompleted → driver-service completes the stop and the mission
       → after the last stop, the route ends and the driver is AVAILABLE
```

| Choice | Reason |
| --- | --- |
| The confirmation has no body | The code was already checked. The driver only confirms that the recipient has the parcel. |
| A repeated confirmation returns the same result | The response can be lost. The driver is then read from `DeliveryCompleted`, because the delivery has no assignment any more. |
| New mission status `COMPLETED` | The mission leaves the current ones, but the driver still sees it until the end of the day. |
| A route also ends when a cancellation removes its last stops | Otherwise the driver would stay `BUSY` and could not end the shift. |
| The code is accepted but the parcel is not handed over | The driver does not confirm, keeps the parcel, and the delivery stays open. The incident report comes with SDA-194. |

Migration V13 of `driver-service` adds `MISSIONS.COMPLETED_AT` and the status `COMPLETED`.

Deploy `driver-service`, Flutter and the administration before `delivery-service`. An older application refuses the whole list when it meets `DELIVERED`, and an older Flutter does the same with a `COMPLETED` mission.

### Left for the next tickets

- Report a failed exchange as an incident: done in [SDA-194](us-04-03-incidents-returns.md).
- Notify the client from `DeliveryCompleted`: EPIC-06. Until then, the client sees `Delivered` and its time in the application.

## ST-04-02-04 — Tests and API documentation (SDA-193)

The order of the requests is in the [delivery contract](../../contracts/delivery-service/v2.md#68-drop-off-by-the-driver--drv-05). The new [drop-off journey](../../../tests/e2e/README.md#drop-off-journey) runs in the CI with the real services.

| Subject | Evidence |
| --- | --- |
| Nominal handover, real time, end of the contact | `DeliveryCqrsContract`, drop-off journey |
| Codes: wrong, blocked, replaced, code of the sender | `OneTimeCodeTest`, `OneTimeCodesTest`, `DeliveryCqrsContract`, drop-off journey |
| Expired code | `OneTimeCodesTest`, `DeliveryCqrsContract` |
| Failed exchange after an accepted code | Drop-off journey |
| Repeated or simultaneous confirmations | `DropOffHandlerIT`, `DeliveryCqrsContract`, drop-off journey |
| Final state | `DeliveryExecutionTest`, `DeliveryCqrsContract`, drop-off journey |
| Roles, and delivery of another driver | `DeliveryCqrsContract`, drop-off journey |
| Load, next stop and end of the route | `AssignmentIT`, drop-off journey |

Decision on the open question: if the code is accepted but the exchange fails, the driver does not confirm and keeps the parcel. The delivery stays `IN_TRANSIT` until the incident of SDA-194.

The driver screens are covered by [US-04-06](us-04-06-flutter-delivery-execution.md).

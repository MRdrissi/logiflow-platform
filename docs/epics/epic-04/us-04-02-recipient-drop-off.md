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

### Left for the next tickets

- Verify the code of the recipient: SDA-191.
- Hand over the parcel, complete the stop and end the route after the last one.
- The end-to-end test stops after the pickup. The drop-off has only been tested service by service.

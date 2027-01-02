# US-06-01 — Notification Service

The business events become notifications for the right people, once. The sending is simulated: the SMS codes, FCM and the screens come with US-06-02 to US-06-04.

The catalog, the rules and the API are in the [notification contract](../../contracts/notification-service/v1.md), the events in the [messaging contract](../../contracts/messaging/v1.md).

## ST-06-01-01 — Catalog and architecture (SDA-260)

| Choice | Reason |
| --- | --- |
| A delay is announced from 5 minutes to the client and 15 minutes to the administrators | INC-014 of the SFD announces 8 minutes to the client. |
| No notification for the small steps | The tracking already shows them. |
| One notification shared by all the administrators | They supervise the same operations. |
| The SMS codes stay in `delivery-service` | This database must never contain a code. |
| The texts contain a public reference, never a name or an address | A notification can be read on a locked phone. |

## ST-06-01-02 — Service (SDA-261)

Port 6068, schema `LOGIFLOW_NOTIFICATION`, subscriber `NOTIFICATION_SERVICE` on both queues, route `/api/notifications/**`.

Before the first start, add its password to `.env`. The next `docker compose up` creates the schema and the subscriber, and keeps the existing data.

```powershell
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); Add-Content .env "`nORACLE_NOTIFICATION_PASSWORD=$(-join ($b | ForEach-Object { $_.ToString('x2') }))"
```

The heap is limited to 160 MB in `compose.yaml`. While the service is stopped, its messages wait in the queues.

## ST-06-01-03 — From the events to the notifications (SDA-262)

| Choice | Reason |
| --- | --- |
| A copy of each delivery with its reference, client, driver and promised time | The events do not repeat them, and no other service is called. |
| The client account comes from `DeliveryCreated`, like for the tracking (US-05-01) | Without it, nobody knows whom to notify. |
| Two new messages: `DeliveryTransferPlanned` and `DeliveryReplacementNotFound` | Only `driver-service` knew that a driver must receive a parcel, or that nobody can. |
| Early messages are kept until the previous ones arrive | The two queues are independent. |

Migration V22 of `driver-service` publishes a missing replacement once per breakdown. Update `delivery-service` and `tracking-service` before `driver-service`.

## ST-06-01-04 — Retries and failures (SDA-263)

Five attempts in 30 minutes, then `FAILED` and an alert for the administrators. Each channel has its own task, and no transaction stays open during a sending.

## ST-06-01-05 — Tests (SDA-264)

| Subject | Evidence |
| --- | --- |
| Catalog, recipients and delays | `DeliveryNotificationsTest` |
| Replay, reception order, retention, privacy | `NotificationFlowIT` |
| Retries, definitive failure, alert | `NotificationSendingTest`, `NotificationFlowIT` |
| Roles and tokens | `NotificationSecurityIT` |
| Messages of the other services | `BreakdownIT`, `AssignmentProposalHandlerTest`, `DeliveryMessageSerializerTest` |

Checked with the real services on the isolated platform, on 2 January 2027:

| Scenario | Result |
| --- | --- |
| The five end-to-end journeys | All the checks pass. 54 simulated push messages for 54 notifications, none repeated, although messages were copied with the same ID and with a new one. |
| Breakdown with the parcel on board | Interruption and resumption for the client, route updated for the other driver, incident for the administrators |
| Provider stopped | First attempt failed, second one sent a minute later |
| `notification-service` stopped during a departure | The message waited in the queue, the client was notified at the restart |
| History read by a client | `403` |

![Simulated push messages in Mailpit](../../screenshots/epic-06/us-06-01/simulated-push.png)

The end-to-end job of the CI starts this service, so its image, its schema and its start are checked. The journeys do not read its notifications, and its Oracle tests only run locally.

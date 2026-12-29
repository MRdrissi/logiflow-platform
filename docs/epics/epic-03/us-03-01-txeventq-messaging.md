# US-03-01 — TxEventQ and Reliable Messaging

## 1. Objective

Let microservices exchange events reliably through Oracle TxEventQ. A message is published in the same transaction as the business change, applied once by its consumer, retried a limited number of times, then kept in an exception queue.

`delivery-service` publishes its events and provides a reusable consumer. This user story also prepares the schema, queue and subscriber of `driver-service`, created in [US-03-02](us-03-02-driver-service.md).

## 2. Architecture

```text
Command → one Oracle transaction in delivery-service
            receipt + event + projection + message
                                 ↓ COMMIT
                         DELIVERY_EVENTS_Q
                                 ↓
          one Oracle transaction in the consumer
            dequeue + PROCESSED_MESSAGES + business effect
                                 ↓ repeated failures
                         DELIVERY_EVENTS_EQ
```

There is no external broker and no Outbox table: the queues are in the same database as the Event Store.

## 3. Queues

Schema `LOGIFLOW_MESSAGING` owns the queues. It has no password and accepts no connection.

| Queue | Publisher | Consumer | Subscriber | Exception queue |
|---|---|---|---|---|
| `DELIVERY_EVENTS_Q` | `LOGIFLOW_DELIVERY` | `LOGIFLOW_DRIVER` | `DRIVER_SERVICE` | `DELIVERY_EVENTS_EQ` |
| `DRIVER_EVENTS_Q` | `LOGIFLOW_DRIVER` | `LOGIFLOW_DELIVERY` | `DELIVERY_SERVICE` | `DRIVER_EVENTS_EQ` |

`oracle-init` runs the idempotent scripts of `infra/oracle/scripts/messaging/`. The naming convention, the privileges and the rules for changing a queue are in [Oracle Schema Provisioning](../../../infra/oracle/scripts/README.md#messaging).

## 4. Message Contract

Messages follow the [Messaging Contract v1](../../contracts/messaging/v1.md): one JSON envelope for every queue, the `DeliveryCreated` and `DeliveryCancelled` payloads, and the compatibility rules.

| Field | Use |
|---|---|
| `messageId` | Deduplication. Equal to the `eventId` of the stored event. |
| `type`, `schemaVersion` | Select the processing |
| `aggregate.version` | Detects events received out of order |
| `correlationId` | Links the message to the original command |

Contacts, prices and client identifiers are not published.

## 5. Publication

`JdbcDeliveryEventStore.append` calls `DeliveryEventPublisher` after the projection. The enqueue uses `ON_COMMIT` visibility:

- a commit leaves exactly one message per event;
- a rollback leaves no message;
- a failed enqueue also cancels the event and the projection;
- an identical retry of a command publishes nothing.

The publisher must set the `exception_queue` property of each message. Creating the exception queue is not enough: without this property, a rejected message stays in the main queue in the `RETRYEXPIRED` state.

## 6. Consumption and Idempotency

The classes are in `infrastructure/messaging/` of `delivery-service`.

| Class | Role |
|---|---|
| `MessageHandler` | Interface to implement: queue, subscriber and processing |
| `MessageConsumer` | Consumes one message in one transaction |
| `MessageListener` | Runs one thread per handler, waits after a failure, starts and stops with the service |
| `MessageEnvelope` | Reads and validates the envelope |

Migration `V7__create_processed_messages.sql` creates `PROCESSED_MESSAGES`, whose primary key is `MESSAGE_ID`.

| Situation | Result |
|---|---|
| New message | Registered, processed and removed in one commit |
| Message already registered | Removed without calling the handler |
| Invalid envelope or handler exception | Rollback: the message returns to the queue |
| Fifth failure (`max_retries = 5`) | Oracle moves the message to the exception queue |
| Service stopped | Messages wait in the queue. The current one is completed first. |

TxEventQ has no retry delay. The listener waits 1, 2, 4, 8, then 16 seconds after consecutive failures. A message that always fails is therefore set aside after about 15 seconds, and does not block the next ones.

Logs contain the message ID, type and correlation ID, never the payload.

## 7. Connecting a Service

### Publish

1. Provision the schema, queue, exception queue and privileges with `oracle-init`.
2. Document the events in the messaging contract.
3. Enqueue with `DBMS_AQ.ENQUEUE` through `JdbcTemplate`, inside the business transaction. Use `DeliveryEventPublisher` as a model, with your own queue and exception queue.

### Consume

1. Provision the subscriber, and `DEQUEUE` on the queue and its exception queue.
2. Copy `MessageEnvelope` and the `consumer` package into the service. Services share no Java module.
3. Create the `PROCESSED_MESSAGES` table with a Flyway migration of the service.
4. Declare one handler per queue. The listener starts automatically:

```java
@Component
class DeliveryEventHandler implements MessageHandler {

    @Override
    public String queue() {
        return "LOGIFLOW_MESSAGING.DELIVERY_EVENTS_Q";
    }

    @Override
    public String subscriber() {
        return "DRIVER_SERVICE";
    }

    @Override
    public void handle(MessageEnvelope message) {

        if (message.schemaVersion() != 1) {
            throw new IllegalArgumentException("Unsupported message version");
        }

        switch (message.type()) {
            case "DeliveryCreated" -> { /* business effect, using JdbcTemplate */ }
            case "DeliveryCancelled" -> { /* business effect, using JdbcTemplate */ }
            default -> throw new IllegalArgumentException("Unknown message type");
        }
    }
}
```

The handler runs in the consumer transaction. Keep every effect in the same database: an HTTP call would not be rolled back. Never quote the payload in an exception, because it is logged.

## 8. Diagnosis

Run these read-only commands from the repository root. They connect as `SYSTEM`, for local development only. Replace the queue names to inspect the other queue.

### Message states

```powershell
@'
SET LINESIZE 200 PAGESIZE 100
COLUMN queue FORMAT A22
COLUMN msg_state FORMAT A15
COLUMN consumer_name FORMAT A18
SELECT q.queue, q.consumer_name, q.msg_state, COUNT(*) AS messages
FROM LOGIFLOW_MESSAGING.AQ$DELIVERY_EVENTS_Q q
GROUP BY q.queue, q.consumer_name, q.msg_state
ORDER BY 1, 2, 3;
'@ | docker compose exec -T oracle-db bash -c 'sqlplus -s system/\"$ORACLE_PWD\"@//localhost:1521/FREEPDB1'
```

| State | Meaning |
|---|---|
| `READY` | Waiting for its consumer |
| `PROCESSED` | Consumed. Oracle removes it later. |
| `RETRYEXPIRED` | Retry limit reached, no longer delivered |

### Exception queue

This command browses the messages without removing them. Only the ID and type are displayed, because payloads contain addresses.

```powershell
@'
SET SERVEROUTPUT ON LINESIZE 200
DECLARE
    options DBMS_AQ.DEQUEUE_OPTIONS_T;
    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
    queue_message_id RAW(16);
    content JSON;
    summary VARCHAR2(200);
    found NUMBER := 0;
    no_message EXCEPTION;
    PRAGMA EXCEPTION_INIT(no_message, -25228);
BEGIN
    options.consumer_name := 'DRIVER_SERVICE';
    options.dequeue_mode := DBMS_AQ.BROWSE;
    options.navigation := DBMS_AQ.FIRST_MESSAGE;
    options.wait := DBMS_AQ.NO_WAIT;
    BEGIN
        LOOP
            DBMS_AQ.DEQUEUE(
                queue_name => 'LOGIFLOW_MESSAGING.DELIVERY_EVENTS_EQ',
                dequeue_options => options,
                message_properties => properties,
                payload => content,
                msgid => queue_message_id
            );
            found := found + 1;
            SELECT JSON_VALUE(content, '$.messageId') || ' ' || JSON_VALUE(content, '$.type')
            INTO summary FROM dual;
            DBMS_OUTPUT.PUT_LINE(summary);
            options.navigation := DBMS_AQ.NEXT_MESSAGE;
        END LOOP;
    EXCEPTION
        WHEN no_message THEN NULL;
    END;
    DBMS_OUTPUT.PUT_LINE('Messages in the exception queue: ' || found);
END;
/
'@ | docker compose exec -T oracle-db bash -c 'sqlplus -s system/\"$ORACLE_PWD\"@//localhost:1521/FREEPDB1'
```

An exception queue is read under the name of the subscriber that rejected the message. Search the service logs for `Message rejected` to find the cause.

### Common problems

| Symptom | Cause and action |
|---|---|
| `oracle-init` requires `ORACLE_DRIVER_PASSWORD` | Add it to `.env`, then run `docker compose up -d`. `docker compose start` keeps the old container configuration. |
| `ORA-01031` | The schema has no privilege on this queue |
| `ORA-25231` | The dequeue does not name its subscriber |
| `ORA-25228` | No message available: normal for an empty queue |
| `RETRYEXPIRED`, but nothing in the exception queue | The publisher did not set `exception_queue` |
| Messages stay `READY` | The consumer is stopped, or no `MessageHandler` is declared |

## 9. Automated Tests

Unit tests run without external services:

| Test class | Tests |
|---|---:|
| `MessageEnvelopeTest` | 14 |
| `DeliveryMessageSerializerTest` | 2 |
| `MessageListenerTest` | 1 |
| **Total** | **17** |

Oracle integration tests are in the `integration/messaging/` test package of `delivery-service`:

| Test class | Scope | Tests |
|---|---|---:|
| `MessagingAccessIT` | Queue privileges | 5 |
| `DeliveryPublicationIT` | Commit, rollback, retry, enqueue failure, rejection | 5 |
| `MessageConsumerIT` | Duplicate, retry, exception queue | 3 |
| `MessageListenerIT` | Restart, stop during processing, poison message | 3 |
| **Total** | | **16** |

They run locally only: the CI pipeline has no Oracle database. Run them before pushing a messaging change, from the repository root:

```powershell
foreach ($name in 'ORACLE_DELIVERY_PASSWORD', 'ORACLE_DRIVER_PASSWORD') { Set-Item "Env:$name" ((Get-Content .env | Where-Object { $_ -match "^$name=" }) -replace "^$name=", '') }

.\backend\delivery-service\mvnw.cmd -f .\backend\delivery-service\pom.xml test "-Dtest=MessagingAccessIT,DeliveryPublicationIT,MessageConsumerIT,MessageListenerIT"

Remove-Item Env:ORACLE_DELIVERY_PASSWORD, Env:ORACLE_DRIVER_PASSWORD
```

## 10. Validation Results

| Validation | Result |
|---|---|
| Provisioning replayed on an existing database | PASS |
| Provisioning on a blank database | PASS, at each run of the [end-to-end tests](../../../tests/e2e/README.md) |
| Each service limited to its queues | PASS |
| One message per commit, none after a rollback | PASS |
| Duplicate message applied once | PASS |
| Processing resumed after a restart | PASS |
| Poison message moved to the exception queue | PASS |

## 11. Screenshots

All validation evidence is available in the [screenshots directory](../../screenshots/epic-03/us-03-01/).

- [Queue privileges](../../screenshots/epic-03/us-03-01/02-messaging-queue-privileges.png)
- [Driver queue isolation](../../screenshots/epic-03/us-03-01/03-driver-queue-isolation.png)
- [Exception queue privileges](../../screenshots/epic-03/us-03-01/08-exception-queue-privileges.png)
- [Reliability tests](../../screenshots/epic-03/us-03-01/10-messaging-reliability-tests.png)

## 12. Limitations

- Delivery events wait in `DELIVERY_EVENTS_Q` until `driver-service` consumes them.
- If a queue is missing or stopped, creating or cancelling a delivery fails. No event is stored without its message.
- Putting a message from the exception queue back into its queue is manual. No tool is provided.
- Messages published before ST-03-01-04 do not name an exception queue.
- Oracle grants `DEQUEUE` on a whole queue, not per subscriber.
- The [resilience test](../../../tests/e2e/README.md#messaging-resilience) kills a consumer during a burst of messages, but does not choose the exact moment.

## 13. Conclusion

Delivery events reach TxEventQ in the transaction that creates them. Consumers apply each message once, resume after a restart and keep failed messages available for analysis. The next services can publish and consume with the same contract and components.

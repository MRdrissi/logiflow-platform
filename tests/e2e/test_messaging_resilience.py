"""Resilience test of Oracle TxEventQ, with the real services.

Services and the database are stopped while messages are waiting, each
waiting message is copied, and the delivery projection is rebuilt. The states
of both services must stay consistent.

Only runs on the isolated platform of compose.e2e.yaml: it stops containers
and writes in the queues.
"""
import json
import subprocess
import time

from uuid import uuid4

import test_assignment_journey as journey

from test_assignment_journey import (
    DELIVERIES,
    DRIVERS,
    TRIPS,
    User,
    build_order,
    check,
    create_driver,
    end_shift,
    free_depot,
    start_shift,
    wait_for_routes,
    wait_until,
)
from test_admin_deliveries import ROOT
from test_pkce import ISSUER, get_json, require


PROJECT = "logiflow-e2e"
COMPOSE = [
    "docker", "compose",
    "-f", "compose.yaml", "-f", "tests/e2e/compose.e2e.yaml",
]

DELIVERY_QUEUE = "DELIVERY_EVENTS_Q"
DRIVER_QUEUE = "DRIVER_EVENTS_Q"
TRACKING_QUEUE = "TRACKING_EVENTS_Q"
SUBSCRIBERS = {
    DELIVERY_QUEUE: "DRIVER_SERVICE",
    DRIVER_QUEUE: "DELIVERY_SERVICE",
    TRACKING_QUEUE: "DRIVER_SERVICE",
}

HEALTH_TIMEOUT_SECONDS = 300
MESSAGE_TIMEOUT_SECONDS = 150
BURST = 3

# Statuses of a delivery with a driver.
ACTIVE = "'SCHEDULED', 'PICKING_UP', 'IN_TRANSIT'"

EXPECTED_CHECKS = 26


# ==================================================
# CONTAINERS
# ==================================================

def run_command(*command, text=None):
    result = subprocess.run(
        command, input=text, capture_output=True,
        encoding="utf-8", errors="replace", cwd=ROOT, timeout=300,
    )
    require(
        result.returncode == 0,
        f"{' '.join(command[:4])}: {result.stderr.strip()[-500:]}",
    )

    return result.stdout


def container(service):
    """Finds a container of the isolated platform, and of no other one."""
    found = run_command(
        "docker", "ps", "--all", "--quiet",
        "--filter", f"label=com.docker.compose.project={PROJECT}",
        "--filter", f"label=com.docker.compose.service={service}",
        "--filter", "label=com.docker.compose.oneoff=False",
    ).split()
    require(
        len(found) == 1,
        f"Start the isolated platform first: no container {service} "
        f"in the project {PROJECT}",
    )

    return found[0]


def stop(service):
    run_command("docker", "stop", "--timeout", "30", container(service))


def kill(service):
    """Ends the process at once, like a crash."""
    run_command("docker", "kill", container(service))


def start(service):
    name = container(service)
    run_command("docker", "start", name)

    def healthy():
        return run_command(
            "docker", "inspect", "--format", "{{.State.Health.Status}}", name
        ).strip() == "healthy"

    wait_until(f"Start of {service}", HEALTH_TIMEOUT_SECONDS, healthy)


# ==================================================
# ORACLE
# ==================================================

def sql(statements):
    """Runs SQL*Plus as SYSTEM. Returns the lines printed after 'OUT:'."""
    output = run_command(
        "docker", "exec", "--interactive", container("oracle-db"),
        "bash", "-c",
        'sqlplus -s -L system/"$ORACLE_PWD"@//localhost:1521/FREEPDB1',
        text="WHENEVER SQLERROR EXIT FAILURE\n"
             "SET SERVEROUTPUT ON SIZE UNLIMITED LINESIZE 4000 PAGESIZE 0\n"
             "SET FEEDBACK OFF HEADING OFF DEFINE OFF TRIMSPOOL ON\n"
             + statements + "\nEXIT SUCCESS\n",
    )

    return [
        line[4:].strip() for line in output.splitlines()
        if line.startswith("OUT:")
    ]


def waiting(queue, copy=False):
    """Returns the types of the waiting messages, without removing them.

    With copy, each message is sent twice more: with the same ID, as after a
    new delivery by the broker, and with a new ID, as after a new publication.
    """
    return sql(f"""
DECLARE
    TYPE contents_t IS TABLE OF JSON;
    contents contents_t := contents_t();
    options DBMS_AQ.DEQUEUE_OPTIONS_T;
    properties DBMS_AQ.MESSAGE_PROPERTIES_T;
    message_id RAW(16);
    content JSON;
    message_type VARCHAR2(100);
    no_message EXCEPTION;
    PRAGMA EXCEPTION_INIT(no_message, -25228);

    PROCEDURE send(message IN JSON) IS
        enqueue_options DBMS_AQ.ENQUEUE_OPTIONS_T;
        enqueue_properties DBMS_AQ.MESSAGE_PROPERTIES_T;
    BEGIN
        enqueue_properties.exception_queue :=
            'LOGIFLOW_MESSAGING.{queue[:-1]}EQ';
        DBMS_AQ.ENQUEUE(
            queue_name => 'LOGIFLOW_MESSAGING.{queue}',
            enqueue_options => enqueue_options,
            message_properties => enqueue_properties,
            payload => message,
            msgid => message_id
        );
    END;
BEGIN
    options.consumer_name := '{SUBSCRIBERS[queue]}';
    options.dequeue_mode := DBMS_AQ.BROWSE;
    options.navigation := DBMS_AQ.FIRST_MESSAGE;
    options.wait := DBMS_AQ.NO_WAIT;
    BEGIN
        LOOP
            DBMS_AQ.DEQUEUE(
                queue_name => 'LOGIFLOW_MESSAGING.{queue}',
                dequeue_options => options,
                message_properties => properties,
                payload => content,
                msgid => message_id
            );
            contents.EXTEND;
            contents(contents.COUNT) := content;
            SELECT JSON_VALUE(content, '$.type') INTO message_type FROM dual;
            DBMS_OUTPUT.PUT_LINE('OUT:' || message_type);
            options.navigation := DBMS_AQ.NEXT_MESSAGE;
        END LOOP;
    EXCEPTION
        WHEN no_message THEN NULL;
    END;

    IF {int(copy)} = 1 THEN
        FOR i IN 1 .. contents.COUNT LOOP
            send(contents(i));
            SELECT JSON_TRANSFORM(contents(i), SET '$.messageId' = '{uuid4()}')
            INTO content FROM dual;
            send(content);
        END LOOP;
    END IF;
    COMMIT;
END;
/""")


def rows(query):
    """Returns the rows of a query with one JSON column."""
    return [json.loads(line) for line in sql(f"""
BEGIN
    FOR item IN ({query}) LOOP
        DBMS_OUTPUT.PUT_LINE('OUT:' || item.line);
    END LOOP;
END;
/""")]


def wait_empty(queue):
    wait_until(
        f"Messages of {queue}", MESSAGE_TIMEOUT_SECONDS,
        lambda: waiting(queue) == [],
    )


def recorded(delivery):
    """Counts what both services stored for one delivery."""
    delivery_id = delivery["id"]

    return rows(f"""
        SELECT JSON_OBJECT(
            'events' VALUE (
                SELECT COUNT(*) FROM LOGIFLOW_DELIVERY.DELIVERY_EVENTS
                WHERE DELIVERY_ID = '{delivery_id}'),
            'missions' VALUE (
                SELECT COUNT(*) FROM LOGIFLOW_DRIVER.MISSIONS
                WHERE DELIVERY_ID = '{delivery_id}'),
            'stops' VALUE (
                SELECT COUNT(*) FROM LOGIFLOW_DRIVER.ROUTE_STOPS s
                JOIN LOGIFLOW_DRIVER.MISSIONS m
                  ON m.MISSION_ID = s.MISSION_ID
                WHERE m.DELIVERY_ID = '{delivery_id}')
        ) AS line FROM dual
    """)[0]


def inconsistencies():
    """Compares the event store, the projection and the driver service."""
    return rows(f"""
        SELECT JSON_OBJECT(
            'delivery' VALUE d.DELIVERY_ID, 'status' VALUE d.STATUS
        ) AS line
        FROM LOGIFLOW_DELIVERY.DELIVERY_READ_MODEL d
        LEFT JOIN LOGIFLOW_DRIVER.ASSIGNMENT_REQUESTS r
          ON r.DELIVERY_ID = d.DELIVERY_ID
        WHERE d.AGGREGATE_VERSION <> (
                SELECT MAX(e.AGGREGATE_VERSION)
                FROM LOGIFLOW_DELIVERY.DELIVERY_EVENTS e
                WHERE e.DELIVERY_ID = d.DELIVERY_ID)
           OR NVL(r.LAST_VERSION, 0) <> d.AGGREGATE_VERSION
           OR (SELECT COUNT(*) FROM LOGIFLOW_DRIVER.MISSIONS m
               WHERE m.DELIVERY_ID = d.DELIVERY_ID
                 AND m.REMOVED_AT IS NULL
                 AND m.COMPLETED_AT IS NULL
                 AND m.DRIVER_ID = d.DRIVER_ID)
              <> CASE WHEN d.STATUS IN ({ACTIVE}) THEN 1 ELSE 0 END
           OR (SELECT COUNT(*) FROM LOGIFLOW_DRIVER.MISSIONS m
               WHERE m.DELIVERY_ID = d.DELIVERY_ID
                 AND m.REMOVED_AT IS NULL
                 AND m.COMPLETED_AT IS NULL)
              <> CASE WHEN d.STATUS IN ({ACTIVE}) THEN 1 ELSE 0 END
    """)


def rejected():
    """Counts the messages set aside after too many failures."""
    return rows("""
        SELECT JSON_OBJECT('messages' VALUE COUNT(*)) AS line FROM (
            SELECT MSG_STATE, QUEUE
            FROM LOGIFLOW_MESSAGING.AQ$DELIVERY_EVENTS_Q
            UNION ALL
            SELECT MSG_STATE, QUEUE
            FROM LOGIFLOW_MESSAGING.AQ$DRIVER_EVENTS_Q
            UNION ALL
            SELECT MSG_STATE, QUEUE
            FROM LOGIFLOW_MESSAGING.AQ$TRACKING_EVENTS_Q
        ) WHERE MSG_STATE IN ('RETRYEXPIRED', 'EXPIRED')
             OR QUEUE LIKE '%EVENTS_EQ'
    """)[0]["messages"]


# ==================================================
# SCENARIOS
# ==================================================

def create_delivery(client, depot):
    body = build_order(uuid4().hex[:12], *TRIPS[depot], "DOCUMENTS")
    status, quote = client.call("POST", DELIVERIES + "/quote", body)
    require(status == 200, f"Quote: HTTP {status} {quote}")

    body["quoteId"] = quote["quoteId"]
    status, created = client.call("POST", DELIVERIES, body, uuid4())
    require(status == 201, f"Creation: HTTP {status} {created}")

    return created


def wait_scheduled(client, delivery):
    def scheduled():
        # The Gateway needs a moment after a restart.
        status, current = client.call("GET", f"{DELIVERIES}/{delivery['id']}")
        return (
            current if status == 200 and current["status"] == "SCHEDULED"
            else None
        )

    return wait_until("Assignment", MESSAGE_TIMEOUT_SECONDS, scheduled)


def assignment_with_stopped_consumers(admin, client, account, depot):
    print("\n=== Assignment, each consumer stopped in turn ===\n")

    stop("driver-service")
    delivery = create_delivery(client, depot)
    check(
        "Delivery is created while the driver service is stopped",
        delivery["status"] == "REQUESTED",
    )
    types = waiting(DELIVERY_QUEUE, copy=True)
    check(
        "DeliveryCreated waits in the queue",
        types == ["DeliveryCreated"], str(types),
    )

    # Nobody can read the proposal yet.
    stop("delivery-service")
    start("driver-service")

    def proposed():
        found = waiting(DRIVER_QUEUE)
        return found if "DeliveryAssignmentProposed" in found else None

    types = wait_until("Proposal", MESSAGE_TIMEOUT_SECONDS, proposed)
    wait_empty(DELIVERY_QUEUE)
    types = waiting(DRIVER_QUEUE, copy=True)
    check(
        "Three copies of DeliveryCreated give one proposal",
        types == ["DeliveryAssignmentProposed"], str(types),
    )

    start("delivery-service")
    wait_for_routes(admin)
    current = wait_scheduled(client, delivery)
    wait_empty(DRIVER_QUEUE)
    wait_empty(DELIVERY_QUEUE)
    current = client.read(f"{DELIVERIES}/{delivery['id']}")
    check(
        "Three copies of the proposal give one assignment",
        current["version"] == 2
        and recorded(delivery) == {"events": 2, "missions": 1, "stops": 2},
        f"version {current['version']} {recorded(delivery)}",
    )

    stop("delivery-service")
    path = f"{DRIVERS}/me/missions/{delivery['id']}"
    status, mission = account.call("POST", path + "/acknowledge")
    check(
        "Mission is acknowledged while the delivery service is stopped",
        status == 200 and mission["status"] == "ACKNOWLEDGED",
        f"HTTP {status} {mission}",
    )
    types = waiting(DRIVER_QUEUE, copy=True)
    check(
        "DeliveryAcknowledged waits in the queue",
        types == ["DeliveryAcknowledged"], str(types),
    )

    start("delivery-service")
    wait_for_routes(admin)
    wait_empty(DRIVER_QUEUE)
    after = client.read(f"{DELIVERIES}/{delivery['id']}")
    check(
        "Copies of the acknowledgement do not change the delivery",
        after == current, str(after),
    )

    return after


def cancellation_with_database_restart(admin, client, account, delivery):
    print("\n=== Cancellation, database restarted ===\n")

    mission_path = f"{DRIVERS}/me/missions/{delivery['id']}"
    before = account.read(DRIVERS + "/me/route")

    stop("driver-service")
    status, cancelled = client.call(
        "POST", f"{DELIVERIES}/{delivery['id']}/cancel",
        {
            "expectedVersion": delivery["version"],
            "reason": "CHANGE_OF_PLANS",
            "comment": None,
        },
        uuid4(),
    )
    check(
        "Delivery is cancelled while the driver service is stopped",
        status == 200 and cancelled["status"] == "CANCELLED",
        f"HTTP {status} {cancelled}",
    )
    types = waiting(DELIVERY_QUEUE, copy=True)
    check(
        "DeliveryCancelled waits in the queue",
        types == ["DeliveryCancelled"], str(types),
    )

    stop("oracle-db")
    start("oracle-db")
    types = waiting(DELIVERY_QUEUE)
    check(
        "Waiting messages survive the restart of the database",
        types == ["DeliveryCancelled"] * 3, str(types),
    )

    start("driver-service")
    wait_for_routes(admin)
    wait_empty(DELIVERY_QUEUE)
    mission = account.read(mission_path)
    check(
        "Mission is cancelled and keeps its acknowledgement",
        mission["status"] == "CANCELLED" and mission["acknowledgedAt"],
        str(mission),
    )
    route = account.read(f"{DRIVERS}/me/routes/{before['reference']}")
    check(
        "Three copies of the cancellation change the route once",
        route["stops"] == [] and route["version"] == before["version"] + 1
        and recorded(delivery) == {"events": 3, "missions": 1, "stops": 0},
        f"{before['version']} -> {route['version']} {recorded(delivery)}",
    )
    check(
        "Delivery service works again after the restart of the database",
        client.read(f"{DELIVERIES}/{delivery['id']}") == cancelled,
    )


def crash_during_a_burst(admin, client, account, depot):
    print("\n=== Crash of the driver service during a burst ===\n")

    deliveries = [create_delivery(client, depot) for _ in range(BURST)]
    kill("driver-service")
    start("driver-service")
    wait_for_routes(admin)

    for delivery in deliveries:
        wait_scheduled(client, delivery)

    wait_empty(DRIVER_QUEUE)
    wait_empty(DELIVERY_QUEUE)
    found = [recorded(delivery) for delivery in deliveries]
    check(
        f"{BURST} deliveries have one assignment each after a crash",
        found == [{"events": 2, "missions": 1, "stops": 2}] * BURST,
        str(found),
    )
    missions = {
        mission["deliveryId"]
        for mission in account.read(DRIVERS + "/me/missions")
        if mission["removedAt"] is None
    }
    check(
        "Driver sees each mission once",
        missions == {delivery["id"] for delivery in deliveries},
        str(missions),
    )

    return deliveries


def snapshot(client):
    """What the client can read: list, details and history."""
    page = client.read(DELIVERIES + "?size=100")

    return page, [
        (
            client.read(f"{DELIVERIES}/{delivery['id']}"),
            client.read(f"{DELIVERIES}/{delivery['id']}/history"),
        )
        for delivery in page["content"]
    ]


def rebuild_projection(admin, client):
    print("\n=== Rebuild of the delivery projection ===\n")

    before = snapshot(client)
    stop("delivery-service")
    name = f"{PROJECT}-rebuild-{uuid4().hex[:8]}"

    try:
        run_command(
            *COMPOSE, "run", "--detach", "--no-deps", "--name", name,
            "--env", "DELIVERY_PROJECTION_REBUILD=true",
            "--env", "EUREKA_CLIENT_ENABLED=false",
            "--env", "LOGIFLOW_ASSIGNMENT_ENABLED=false",
            "delivery-service",
        )
        wait_until(
            "Rebuild", HEALTH_TIMEOUT_SECONDS,
            lambda: "Replayed delivery projections"
            in run_command("docker", "logs", name),
        )
        # The transaction ends just after this line of the log.
        time.sleep(3)
        run_command("docker", "stop", name)
        check("Projection is rebuilt from the events", True)
    finally:
        subprocess.run(
            ["docker", "rm", "--force", name],
            capture_output=True, timeout=120,
        )

    check(
        "Rebuild publishes no message",
        waiting(DELIVERY_QUEUE) == [],
    )

    start("delivery-service")
    wait_for_routes(admin)
    after = snapshot(client)
    check(
        "List, details and history are identical after the rebuild",
        after == before,
    )


def cancel_all(client, deliveries):
    for delivery in deliveries:
        path = f"{DELIVERIES}/{delivery['id']}"
        status, _ = client.call("POST", path + "/cancel", {
            "expectedVersion": client.read(path)["version"],
            "reason": "CHANGE_OF_PLANS",
            "comment": None,
        }, uuid4())
        require(status == 200, f"Cancellation: HTTP {status}")


def run():
    for service in ("oracle-db", "delivery-service", "driver-service"):
        container(service)

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    admin = User(metadata, "admin1")
    client = User(metadata, "client1")
    wait_for_routes(admin)

    depot = free_depot(admin)
    driver, account = create_driver(metadata, admin, depot)
    start_shift(driver, account)
    wait_empty(DRIVER_QUEUE)

    delivery = assignment_with_stopped_consumers(
        admin, client, account, depot
    )
    cancellation_with_database_restart(admin, client, account, delivery)
    deliveries = crash_during_a_burst(admin, client, account, depot)
    rebuild_projection(admin, client)

    print("\n=== Final state ===\n")

    found = inconsistencies()
    check("Both services agree on every delivery", found == [], str(found))
    count = rejected()
    check("No message was set aside", count == 0, str(count))

    cancel_all(client, deliveries)
    wait_empty(DELIVERY_QUEUE)
    end_shift(account)

    require(
        journey.passed == EXPECTED_CHECKS,
        f"Unexpected number of checks: {journey.passed}",
    )
    print(f"\nALL TESTS PASSED: {journey.passed}/{EXPECTED_CHECKS}")


if __name__ == "__main__":

    try:
        run()

    except (
        RuntimeError, OSError, ValueError, KeyError,
        subprocess.TimeoutExpired,
    ) as error:
        raise SystemExit(f"[FAIL] {type(error).__name__}: {error}")

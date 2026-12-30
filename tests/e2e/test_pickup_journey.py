"""End-to-end test of the parcel pickup (US-04-01), with the real services.

A driver receives two deliveries. The first parcel is collected with the code
of the SMS. The client then cancels the second delivery while the driver
leaves for it: only one of them succeeds.

Only runs on the isolated platform of compose.e2e.yaml: it leaves a delivery
in transit, and its driver on the route.
"""
import re
import subprocess

from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from urllib.parse import urlencode
from uuid import uuid4

import test_assignment_journey as journey

from test_assignment_journey import (
    ASSIGNMENT_TIMEOUT_SECONDS,
    DELIVERIES,
    DRIVERS,
    MAILPIT,
    TRIPS,
    User,
    build_order,
    check,
    create_driver,
    free_depot,
    start_shift,
    wait_for_routes,
    wait_until,
)
from test_delivery_quote import window
from test_messaging_resilience import (
    DELIVERY_QUEUE,
    DRIVER_QUEUE,
    container,
    inconsistencies,
    rejected,
    wait_empty,
    wait_scheduled,
)
from test_pkce import ISSUER, get_json, require


# The sender of every test order.
SENDER_MAILBOX = "212600000001@sms.logiflow.local"

# Minutes before the pickup and the drop-off of each delivery. Both pickups come
# before both drop-offs.
STOPS = ((5, 90), (10, 150))

EXPECTED_CHECKS = 28


def create_delivery(client, depot, pickup_minutes, destination_minutes):
    body = build_order(uuid4().hex[:12], *TRIPS[depot], "DOCUMENTS")
    now = datetime.now(timezone.utc)

    for stop, minutes in (
        ("pickup", pickup_minutes), ("destination", destination_minutes),
    ):
        body[stop]["timeWindow"] = window(now + timedelta(minutes=minutes))

    status, quote = client.call("POST", DELIVERIES + "/quote", body)
    require(status == 200, f"Quote: HTTP {status} {quote}")

    body["quoteId"] = quote["quoteId"]
    status, created = client.call("POST", DELIVERIES, body, uuid4())
    require(status == 201, f"Creation: HTTP {status} {created}")

    return created


def cancel(client, delivery):
    return client.call(
        "POST", f"{DELIVERIES}/{delivery['id']}/cancel",
        {
            "expectedVersion": delivery["version"],
            "reason": "CHANGE_OF_PLANS",
            "comment": None,
        },
        uuid4(),
    )


def refused(label, answer, status, code):
    # The answer never contains the code of the sender.
    check(
        label, (answer[0], answer[1].get("code")) == (status, code),
        f"HTTP {answer[0]} {answer[1]}",
    )


def sms_code(delivery, mailbox=SENDER_MAILBOX, count=1):
    """Returns the latest code received for one delivery."""
    query = f'to:{mailbox} "{delivery["reference"]}"'

    def received():
        messages = get_json(
            f"{MAILPIT}/api/v1/search?"
            + urlencode({"query": query})
        )["messages"]
        return messages if len(messages) >= count else None

    messages = wait_until("SMS", 30, received)
    # The latest message comes first.
    check(
        f"SMS received: {count}", len(messages) == count, str(len(messages)),
    )

    text = get_json(f"{MAILPIT}/api/v1/message/{messages[0]['ID']}")["Text"]
    code = re.search(r"\b(\d{6})\b", text)
    require(code, "The SMS contains no code")

    return code.group(1)


def mission_path(delivery):
    return f"{DRIVERS}/me/missions/{delivery['id']}"


def leave(account, delivery):
    return account.call("POST", mission_path(delivery) + "/start-pickup")


def wait_mission(account, delivery, field):
    def updated():
        mission = account.read(mission_path(delivery))
        return mission if mission[field] else None

    return wait_until(field, ASSIGNMENT_TIMEOUT_SECONDS, updated)


def route_summary(account):
    route = account.read(DRIVERS + "/me/route")

    return route, [
        (stop["type"], stop["deliveryId"], stop["status"])
        for stop in route["stops"]
    ]


# ==================================================
# SCENARIOS
# ==================================================

def too_late(last_pickup_minutes=STOPS[-1][0]):
    """A route starts on its own day only, and Morocco uses UTC all year."""
    now = datetime.now(timezone.utc)
    last_pickup = now + timedelta(minutes=last_pickup_minutes + 1)

    return last_pickup.date() != now.date()


def departure(client, account, first, second):
    print("\n=== Departure ===\n")

    refused(
        "Driver cannot leave before the acknowledgement",
        leave(account, first), 409, "MISSION_NOT_ACKNOWLEDGED",
    )

    for delivery in (first, second):
        status, answer = account.call(
            "POST", mission_path(delivery) + "/acknowledge"
        )
        require(status == 200, f"Acknowledgement: HTTP {status} {answer}")

    refused(
        "Driver cannot leave for a stop that is not the next one",
        leave(account, second), 409, "STOP_NOT_NEXT",
    )

    status, _ = client.call("POST", mission_path(first) + "/start-pickup")
    check("Client cannot leave for a pickup", status == 403, f"HTTP {status}")

    status, mission = leave(account, first)
    check(
        "Driver leaves for the first pickup",
        status == 200 and mission["pickupRequestedAt"],
        f"HTTP {status} {mission}",
    )
    wait_mission(account, first, "pickupStartedAt")
    current = client.read(f"{DELIVERIES}/{first['id']}")
    check(
        "Client sees the delivery picking up",
        (current["status"], current["version"]) == ("PICKING_UP", 3),
        str(current),
    )
    refused(
        "Client cannot cancel after the departure",
        cancel(client, current), 409, "INVALID_DELIVERY_STATE",
    )


def collection(admin, client, account, delivery):
    print("\n=== Arrival and collection ===\n")

    path = f"{DELIVERIES}/{delivery['id']}/pickup"

    def confirm(user, code):
        return user.call("POST", path + "/confirmation", {"code": code})

    refused(
        "Driver cannot confirm before the arrival",
        confirm(account, "000000"), 409, "INVALID_DELIVERY_STATE",
    )

    for name, user in (("Client", client), ("Administrator", admin)):
        status, _ = user.call("GET", path)
        check(f"{name} cannot use the pickup", status == 403, f"HTTP {status}")

    status, arrived = account.call("POST", path + "/arrival")
    check(
        "Driver arrives and sees the declared parcel",
        status == 200 and arrived["arrivedAt"]
        and arrived["parcel"]["category"] == "DOCUMENTS"
        and arrived["code"]["attemptsLeft"] == 3,
        f"HTTP {status} {arrived}",
    )
    status, repeated = account.call("POST", path + "/arrival")
    check(
        "Repeated arrival changes nothing",
        status == 200 and repeated["arrivedAt"] == arrived["arrivedAt"],
        f"HTTP {status} {repeated}",
    )
    code = sms_code(delivery)
    check("Code is not returned to the driver", code not in str(arrived))
    refused(
        "Another code cannot be asked at once",
        account.call("POST", path + "/code"), 409, "CODE_RESEND_TOO_SOON",
    )

    refused(
        "Wrong code is refused",
        confirm(account, "000000" if code != "000000" else "000001"),
        409, "CODE_INVALID",
    )
    check(
        "Error is counted",
        account.read(path)["code"]["attemptsLeft"] == 2,
    )

    before, _ = route_summary(account)
    status, collected = confirm(account, code)
    check(
        "Right code collects the parcel",
        status == 200 and collected["status"] == "IN_TRANSIT"
        and collected["collectedAt"],
        f"HTTP {status} {collected}",
    )
    status, repeated = confirm(account, code)
    check(
        "Repeated confirmation gives the same answer",
        status == 200 and repeated == collected,
        f"HTTP {status} {repeated}",
    )

    return before


def next_stop(client, account, before, first, second):
    print("\n=== Route after the collection ===\n")

    def loaded():
        route, stops = route_summary(account)
        return (route, stops) if route["load"]["parcelCount"] else None

    route, stops = wait_until(
        "Load of the driver", ASSIGNMENT_TIMEOUT_SECONDS, loaded
    )
    check(
        "Parcel is on board and the next pickup is open",
        route["load"]["parcelCount"] == 1
        and route["completedStops"] == 1
        and route["version"] > before["version"]
        and stops[:2] == [
            ("PICKUP", first["id"], "COMPLETED"),
            ("PICKUP", second["id"], "NEXT"),
        ],
        str(route),
    )

    events = client.read(f"{DELIVERIES}/{first['id']}/history")["events"]
    check(
        "History has each step of the pickup",
        [event["type"] for event in events] == [
            "DeliveryCollected", "DeliveryPickupReached",
            "DeliveryPickupStarted", "DeliveryAssigned", "DeliveryCreated",
        ],
        str(events),
    )


def departure_against_cancellation(client, account, delivery):
    print("\n=== Departure and cancellation at the same time ===\n")

    # Both accounts sign in before the race.
    account.read(mission_path(delivery))
    current = client.read(f"{DELIVERIES}/{delivery['id']}")

    with ThreadPoolExecutor(2) as pool:
        leaving = pool.submit(leave, account, delivery)
        cancelling = pool.submit(cancel, client, current)
        left, cancelled = leaving.result(), cancelling.result()

    # The delivery service decides after the answer to the driver.
    wait_until(
        "Decision", ASSIGNMENT_TIMEOUT_SECONDS,
        lambda: client.read(f"{DELIVERIES}/{delivery['id']}")["status"]
        != "SCHEDULED",
    )
    wait_empty(DRIVER_QUEUE)
    wait_empty(DELIVERY_QUEUE)

    final = client.read(f"{DELIVERIES}/{delivery['id']}")
    mission = account.read(mission_path(delivery))
    details = f"{left} {cancelled} {final} {mission}"

    if cancelled[0] == 200:
        print("The cancellation was saved first.")
        consistent = (
            final["status"] == "CANCELLED"
            and mission["status"] == "CANCELLED"
            and mission["pickupStartedAt"] is None
        )
    else:
        print("The departure was saved first.")
        consistent = (
            cancelled[0] == 409 and left[0] == 200
            and final["status"] == "PICKING_UP"
            and mission["pickupStartedAt"]
        )

    check(
        "Only the first of the two changes is saved",
        consistent and final["version"] == 3, details,
    )


def run():
    if too_late():
        # Shown as a warning by GitHub.
        print("::warning::Pickup journey not run: too close to midnight UTC")
        return

    for service in ("oracle-db", "delivery-service", "driver-service"):
        container(service)

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    admin = User(metadata, "admin1")
    client = User(metadata, "client1")
    wait_for_routes(admin)

    depot = free_depot(admin)
    driver, account = create_driver(metadata, admin, depot)
    start_shift(driver, account)

    deliveries = [
        wait_scheduled(client, create_delivery(client, depot, *minutes))
        for minutes in STOPS
    ]

    for delivery in deliveries:
        wait_until(
            "Mission", ASSIGNMENT_TIMEOUT_SECONDS,
            lambda: account.call("GET", mission_path(delivery))[0] == 200,
        )

    # The windows overlap: the system chooses the order of the pickups.
    _, stops = route_summary(account)
    first, second = sorted(
        deliveries, key=lambda delivery: stops.index(next(
            stop for stop in stops if stop[1] == delivery["id"]
        )),
    )

    departure(client, account, first, second)
    before = collection(admin, client, account, first)
    next_stop(client, account, before, first, second)
    departure_against_cancellation(client, account, second)

    print("\n=== Final state ===\n")

    found = inconsistencies()
    check("Both services agree on every delivery", found == [], str(found))
    count = rejected()
    check("No message was set aside", count == 0, str(count))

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

"""End-to-end test of the handover to the recipient (US-04-02), with the real services.

A driver collects one parcel, brings it to the recipient and checks the code of
the SMS. The exchange first fails: the delivery stays open with the driver. The
handover is then confirmed twice at the same time, and recorded once.

Only runs on the isolated platform of compose.e2e.yaml: it reads its database.
"""
import subprocess

from concurrent.futures import ThreadPoolExecutor

import test_assignment_journey as journey

from test_assignment_journey import (
    ASSIGNMENT_TIMEOUT_SECONDS,
    DELIVERIES,
    DRIVERS,
    User,
    check,
    create_driver,
    free_depot,
    start_shift,
    wait_for_routes,
    wait_until,
)
from test_messaging_resilience import (
    DELIVERY_QUEUE,
    DRIVER_QUEUE,
    container,
    inconsistencies,
    rejected,
    wait_empty,
    wait_scheduled,
)
from test_pickup_journey import (
    cancel,
    create_delivery,
    leave,
    mission_path,
    refused,
    route_summary,
    sms_code,
    too_late,
    wait_mission,
)
from test_pkce import ISSUER, get_json, require


# The recipient of every test order.
RECIPIENT_MAILBOX = "212600000002@sms.logiflow.local"

# Minutes before the pickup and the drop-off.
STOPS = (5, 90)

# Another code can be asked one minute after the previous one.
RESEND_TIMEOUT_SECONDS = 90

EXPECTED_CHECKS = 37


def drop_off(delivery, action=""):
    return f"{DELIVERIES}/{delivery['id']}/drop-off{action}"


def verify(account, delivery, code):
    return account.call(
        "POST", drop_off(delivery, "/verification"), {"code": code}
    )


def confirm(user, delivery):
    return user.call("POST", drop_off(delivery, "/confirmation"))


def leave_for_drop_off(account, delivery):
    return account.call("POST", mission_path(delivery) + "/start-drop-off")


# ==================================================
# SCENARIOS
# ==================================================

def collection(account, delivery):
    """The steps already checked by the pickup journey. Returns the code used."""
    pickup = f"{DELIVERIES}/{delivery['id']}/pickup"

    status, answer = account.call(
        "POST", mission_path(delivery) + "/acknowledge"
    )
    require(status == 200, f"Acknowledgement: HTTP {status} {answer}")
    status, answer = leave(account, delivery)
    require(status == 200, f"Departure: HTTP {status} {answer}")
    wait_mission(account, delivery, "pickupStartedAt")

    refused(
        "Driver cannot leave for the drop-off without the parcel",
        leave_for_drop_off(account, delivery), 409, "STOP_NOT_NEXT",
    )

    status, answer = account.call("POST", pickup + "/arrival")
    require(status == 200, f"Arrival: HTTP {status} {answer}")
    code = sms_code(delivery)
    status, answer = account.call(
        "POST", pickup + "/confirmation", {"code": code}
    )
    require(status == 200, f"Collection: HTTP {status} {answer}")

    wait_until(
        "Load of the driver", ASSIGNMENT_TIMEOUT_SECONDS,
        lambda: route_summary(account)[0]["load"]["parcelCount"] == 1,
    )

    return code


def arrival(admin, client, account, delivery):
    print("\n=== Departure and arrival ===\n")

    refused(
        "Driver cannot arrive before the departure",
        account.call("POST", drop_off(delivery, "/arrival")),
        409, "INVALID_DELIVERY_STATE",
    )

    status, mission = leave_for_drop_off(account, delivery)
    check(
        "Driver leaves for the recipient",
        status == 200 and mission["dropOffRequestedAt"],
        f"HTTP {status} {mission}",
    )
    wait_mission(account, delivery, "dropOffStartedAt")
    refused(
        "Driver cannot check a code before the arrival",
        verify(account, delivery, "000000"), 409, "INVALID_DELIVERY_STATE",
    )

    status, arrived = account.call("POST", drop_off(delivery, "/arrival"))
    check(
        "Driver arrives and the delivery stays in transit",
        status == 200 and arrived["arrivedAt"]
        and arrived["status"] == "IN_TRANSIT"
        and arrived["code"]["attemptsLeft"] == 3,
        f"HTTP {status} {arrived}",
    )

    for name, user in (("Client", client), ("Administrator", admin)):
        status, _ = confirm(user, delivery)
        check(f"{name} cannot confirm", status == 403, f"HTTP {status}")


def invalid_codes(account, delivery, pickup_code):
    """Returns the code that replaces the blocked one."""
    print("\n=== Invalid codes ===\n")

    code = sms_code(delivery, RECIPIENT_MAILBOX)
    check("Recipient has another code than the sender", code != pickup_code)
    wrong = next(
        value for value in ("000000", "000001", "000002")
        if value not in (code, pickup_code)
    )

    refused(
        "Code of the sender is refused",
        verify(account, delivery, pickup_code), 409, "CODE_INVALID",
    )
    refused(
        "Wrong code is refused",
        verify(account, delivery, wrong), 409, "CODE_INVALID",
    )
    refused(
        "Third error blocks the code",
        verify(account, delivery, wrong), 409, "CODE_BLOCKED",
    )
    refused(
        "Right code is refused once blocked",
        verify(account, delivery, code), 409, "CODE_BLOCKED",
    )
    refused(
        "Handover is refused without the verification",
        confirm(account, delivery), 409, "INVALID_DELIVERY_STATE",
    )

    def resent():
        status, answer = account.call("POST", drop_off(delivery, "/code"))
        if status == 200:
            return answer
        require(
            answer.get("code") == "CODE_RESEND_TOO_SOON",
            f"Resend: HTTP {status} {answer}",
        )
        return None

    answer = wait_until("Another code", RESEND_TIMEOUT_SECONDS, resent)
    check(
        "Another code gives three new attempts",
        answer["code"]["attemptsLeft"] == 3, str(answer),
    )

    replaced = sms_code(delivery, RECIPIENT_MAILBOX, count=2)
    refused(
        "Replaced code is refused",
        verify(account, delivery, code), 409, "CODE_INVALID",
    )

    return replaced


def failed_exchange(client, account, delivery, code):
    print("\n=== Code accepted, exchange failed ===\n")

    status, verified = verify(account, delivery, code)
    check(
        "Right code verifies the recipient",
        status == 200 and verified["verifiedAt"]
        and verified["status"] == "IN_TRANSIT"
        and verified["deliveredAt"] is None,
        f"HTTP {status} {verified}",
    )

    # The driver does not confirm.
    wait_empty(DELIVERY_QUEUE)
    current = client.read(f"{DELIVERIES}/{delivery['id']}")
    check(
        "Delivery stays open and the client can call the driver",
        current["status"] == "IN_TRANSIT" and current.get("driver"),
        str(current),
    )
    route, stops = route_summary(account)
    mission = account.read(mission_path(delivery))
    check(
        "Driver keeps the parcel",
        route["load"]["parcelCount"] == 1
        and stops[-1] == ("DROP_OFF", delivery["id"], "NEXT")
        and mission["status"] == "ACKNOWLEDGED",
        f"{route} {mission}",
    )
    refused(
        "Driver cannot end the shift with a parcel on board",
        account.call("POST", DRIVERS + "/me/shift/end"), 409, "DRIVER_BUSY",
    )


def handover(admin, client, account, delivery):
    print("\n=== Two confirmations at the same time ===\n")

    with ThreadPoolExecutor(2) as pool:
        answers = list(pool.map(
            lambda _: confirm(account, delivery), range(2)
        ))

    status, delivered = answers[0]
    check(
        "Both confirmations give the same handover",
        status == 200 and answers[0] == answers[1]
        and delivered["status"] == "DELIVERED" and delivered["deliveredAt"],
        str(answers),
    )

    path = f"{DELIVERIES}/{delivery['id']}"
    events = client.read(path + "/history")["events"]
    check(
        "History has each step once, with the real time",
        [event["type"] for event in events] == [
            "DeliveryCompleted", "DeliveryRecipientVerified",
            "DeliveryDropOffReached", "DeliveryDropOffStarted",
            "DeliveryCollected", "DeliveryPickupReached",
            "DeliveryPickupStarted", "DeliveryAssigned", "DeliveryCreated",
        ] and events[0]["occurredAt"] == delivered["deliveredAt"],
        str(events),
    )

    for name, user in (("Client", client), ("Administrator", admin)):
        seen = user.read(path)
        check(
            f"{name} sees the delivery delivered, without the driver",
            seen["status"] == "DELIVERED" and not seen.get("driver")
            and not seen.get("assignment"),
            str(seen),
        )

    refused(
        "Client cannot cancel a delivered parcel",
        cancel(client, client.read(path)), 409, "INVALID_DELIVERY_STATE",
    )

    return delivered


def end_of_route(account, delivery, delivered):
    print("\n=== End of the route ===\n")

    mission = wait_mission(account, delivery, "completedAt")
    check(
        "Mission is completed at the time of the handover",
        mission["status"] == "COMPLETED"
        and mission["completedAt"] == delivered["deliveredAt"],
        str(mission),
    )
    refused(
        "No stop remains",
        account.call("GET", DRIVERS + "/me/route"), 404, "ROUTE_NOT_FOUND",
    )

    status, profile = account.call("POST", DRIVERS + "/me/shift/end")
    check(
        "Driver is free again and ends the shift",
        status == 200 and profile["availability"] == "OFFLINE",
        f"HTTP {status} {profile}",
    )


def run():
    if too_late(STOPS[0]):
        # Shown as a warning by GitHub.
        print("::warning::Drop-off journey not run: too close to midnight UTC")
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

    delivery = wait_scheduled(client, create_delivery(client, depot, *STOPS))
    wait_until(
        "Mission", ASSIGNMENT_TIMEOUT_SECONDS,
        lambda: account.call("GET", mission_path(delivery))[0] == 200,
    )

    pickup_code = collection(account, delivery)
    arrival(admin, client, account, delivery)
    code = invalid_codes(account, delivery, pickup_code)
    failed_exchange(client, account, delivery, code)
    delivered = handover(admin, client, account, delivery)
    end_of_route(account, delivery, delivered)

    print("\n=== Final state ===\n")

    wait_empty(DRIVER_QUEUE)
    wait_empty(DELIVERY_QUEUE)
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

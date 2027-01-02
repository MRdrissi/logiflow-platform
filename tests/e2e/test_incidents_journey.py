"""End-to-end test of the incidents and returns (US-04-03), with the real services.

Three deliveries fail in three ways: before the collection, after two absences
of the recipient, and after a breakdown followed by a refusal. The parcels on
board go back to the sender, and only the system closes the deliveries.

Only runs on the isolated platform of compose.e2e.yaml: it reads its database,
and moves the arrivals and the next attempts back instead of waiting.
"""
import json
import subprocess

from datetime import datetime, timezone
from urllib.request import Request, urlopen
from uuid import uuid4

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
    TRACKING_QUEUE,
    container,
    inconsistencies,
    rejected,
    sql,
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


INCIDENTS = DRIVERS + "/me/incidents"
TRANSFERS = DRIVERS + "/me/transfers"
TRACKING = DRIVERS.replace("/drivers", "/tracking")

# Minutes before the pickup and the drop-off.
STOPS = (5, 90)
# Another delivery, whose pickup has not started when the vehicle breaks down.
LATER_STOPS = (60, 150)

# A second attempt must fit in the current day.
DAY_MARGIN_MINUTES = 120

EXPECTED_CHECKS = 82


# ==================================================
# STEPS
# ==================================================

def report(user, reason, delivery=None):
    return user.call("POST", INCIDENTS, {
        "scope": "DELIVERY" if delivery else "ROUTE",
        "reason": reason,
        "deliveryId": delivery["id"] if delivery else None,
    }, uuid4())


def reported(user, reason, delivery=None):
    status, incident = report(user, reason, delivery)
    require(status == 201, f"{reason}: HTTP {status} {incident}")

    return incident


def send_position(account, latitude, longitude):
    """Sends the current position, once the tour is known. Returns its time."""
    measured = datetime.now(timezone.utc).isoformat(timespec="milliseconds")
    body = {"positions": [{
        "measuredAt": measured.replace("+00:00", "Z"),
        "latitude": latitude, "longitude": longitude,
    }]}

    def accepted():
        status, answer = account.call(
            "POST", TRACKING + "/me/positions", body
        )
        require(status == 200, f"Positions: HTTP {status} {answer}")
        return answer["accepted"] + answer["duplicates"] == 1

    wait_until("Tour", ASSIGNMENT_TIMEOUT_SECONDS, accepted)
    wait_empty(TRACKING_QUEUE)

    return body


def tracking(user, delivery, status):
    """Waits for this status, then returns the last position."""
    return followed(user, delivery, status)["position"]


def followed(user, delivery, status, arrival=False):
    """Waits for this status, and for the estimated arrival if needed."""
    def reached():
        current = user.read(f"{TRACKING}/deliveries/{delivery['id']}")
        return current if current["status"] == status and (
            current["estimatedArrivalAt"] or not arrival) else None

    return wait_until(
        f"Tracking {status}", ASSIGNMENT_TIMEOUT_SECONDS, reached
    )


def first_event(user, path):
    """Opens a stream through the Gateway and returns its first state.

    Call it after a request of the same user, which renews the token.
    """
    request = Request(journey.GATEWAY + TRACKING + path, headers={
        "Authorization": "Bearer " + user.token,
        "Accept": "text/event-stream",
    })

    with urlopen(request, timeout=30) as stream:
        for line in stream:
            if line.startswith(b"data:"):
                return json.loads(line[5:])


def same_place(position, latitude, longitude):
    return (position is not None
            and abs(position["latitude"] - latitude) < 1e-6
            and abs(position["longitude"] - longitude) < 1e-6)


def step(account, path):
    status, answer = account.call("POST", path)
    require(status == 200, f"{path}: HTTP {status} {answer}")

    return answer


def move_back(delivery, column, minutes):
    """Makes the services believe that this time has passed."""
    sql(f"""
        UPDATE LOGIFLOW_DRIVER.MISSIONS
        SET {column} = {column} - NUMTODSINTERVAL({minutes}, 'MINUTE')
        WHERE DELIVERY_ID = '{delivery["id"]}'
          AND REMOVED_AT IS NULL AND COMPLETED_AT IS NULL;
        COMMIT;
    """)


def timeline(admin, incident, last):
    """Waits for the last step, then returns every one of them."""
    def decided():
        steps = admin.read(f"{DRIVERS}/incidents/{incident['id']}")["timeline"]
        return steps if steps[-1]["type"] == last else None

    return wait_until(last, ASSIGNMENT_TIMEOUT_SECONDS, decided)


def current_driver(account):
    return account.read(DRIVERS + "/me")["id"]


def types(steps):
    return [item["type"] for item in steps]


def go_to_pickup(account, delivery):
    status, answer = leave(account, delivery)
    require(status == 200, f"Departure: HTTP {status} {answer}")
    wait_mission(account, delivery, "pickupStartedAt")
    step(account, f"{DELIVERIES}/{delivery['id']}/pickup/arrival")
    wait_mission(account, delivery, "pickupReachedAt")


def collect(account, delivery):
    go_to_pickup(account, delivery)
    status, answer = account.call(
        "POST", f"{DELIVERIES}/{delivery['id']}/pickup/confirmation",
        {"code": sms_code(delivery)},
    )
    require(status == 200, f"Collection: HTTP {status} {answer}")
    wait_until(
        "Load of the driver", ASSIGNMENT_TIMEOUT_SECONDS,
        lambda: route_summary(account)[0]["load"]["parcelCount"] == 1,
    )


def go_to_recipient(account, delivery):
    step(account, mission_path(delivery) + "/start-drop-off")
    wait_mission(account, delivery, "dropOffStartedAt")
    step(account, f"{DELIVERIES}/{delivery['id']}/drop-off/arrival")
    wait_mission(account, delivery, "dropOffReachedAt")


def assigned(client, account, depot, stops=STOPS):
    """Creates a delivery, received and acknowledged by the driver."""
    delivery = wait_scheduled(client, create_delivery(client, depot, *stops))
    wait_until(
        "Mission", ASSIGNMENT_TIMEOUT_SECONDS,
        lambda: account.call("GET", mission_path(delivery))[0] == 200,
    )
    step(account, mission_path(delivery) + "/acknowledge")

    return delivery


def closed_as_failed(client, account, delivery, history):
    path = f"{DELIVERIES}/{delivery['id']}"

    def failed():
        current = client.read(path)
        return current if current["status"] == "FAILED" else None

    current = wait_until("Closure", ASSIGNMENT_TIMEOUT_SECONDS, failed)
    events = client.read(path + "/history")["events"]
    check(
        "Client sees the failed delivery without its driver",
        not current.get("driver") and not current.get("assignment"),
        str(current),
    )
    check(
        "History has each step once",
        [event["type"] for event in reversed(events)] == history, str(events),
    )
    mission = wait_mission(account, delivery, "completedAt")
    check(
        "Mission is closed as failed",
        mission["status"] == "FAILED", str(mission),
    )
    refused(
        "Nothing can be reported on a closed delivery",
        report(account, "HANDOVER_FAILED", delivery),
        409, "MISSION_COMPLETED",
    )


def availability(account, expected):
    wait_until(
        f"Driver {expected}", ASSIGNMENT_TIMEOUT_SECONDS,
        lambda: account.read(DRIVERS + "/me")["availability"] == expected,
    )
    check(f"Driver is {expected}", True)


def give_back(client, account, delivery, sender_codes):
    """The sender takes the parcel back. Their previous codes are not enough."""
    path = f"{DELIVERIES}/{delivery['id']}/return"

    refused(
        "Driver cannot give the parcel back before the departure",
        account.call("POST", path + "/arrival"),
        409, "INVALID_DELIVERY_STATE",
    )
    step(account, mission_path(delivery) + "/start-return")
    wait_mission(account, delivery, "returnStartedAt")
    arrived = step(account, path + "/arrival")
    code = sms_code(delivery, count=sender_codes)
    check(
        "Return code goes to the sender, not to the driver",
        arrived["status"] == "IN_TRANSIT" and code not in str(arrived),
    )
    wrong = "000000" if code != "000000" else "000001"
    refused(
        "Parcel is not returned with a wrong code",
        account.call("POST", path + "/confirmation", {"code": wrong}),
        409, "CODE_INVALID",
    )
    status, _ = client.call("POST", path + "/confirmation", {"code": code})
    check("Client cannot confirm the return", status == 403, f"HTTP {status}")
    status, returned = account.call(
        "POST", path + "/confirmation", {"code": code}
    )
    check(
        "Code of the sender returns the parcel and closes the delivery",
        status == 200 and returned["status"] == "FAILED"
        and returned["returnedAt"],
        f"HTTP {status} {returned}",
    )


# ==================================================
# SCENARIOS
# ==================================================

def failure_before_collection(admin, client, account, depot):
    print("\n=== Failure before the collection ===\n")

    delivery = assigned(client, account, depot)
    refused(
        "Absence cannot be reported before the arrival",
        report(account, "SENDER_UNAVAILABLE", delivery),
        409, "DRIVER_NOT_ARRIVED",
    )
    go_to_pickup(account, delivery)

    for name, user in (("Client", client), ("Administrator", admin)):
        status, _ = report(user, "SENDER_UNAVAILABLE", delivery)
        check(f"{name} cannot report", status == 403, f"HTTP {status}")

    refused(
        "Absence cannot be reported before ten minutes",
        report(account, "SENDER_UNAVAILABLE", delivery),
        409, "WAIT_NOT_OVER",
    )

    incident = reported(account, "PARCEL_NOT_COMPLIANT", delivery)
    steps = timeline(admin, incident, "ATTEMPT_RESCHEDULED")
    check(
        "Parcel that does not match is a failed attempt, not a closure",
        types(steps) == ["REPORTED", "ATTEMPT_RESCHEDULED"]
        and steps[-1]["attempt"] == 1 and steps[-1]["nextAttemptAt"]
        and client.read(f"{DELIVERIES}/{delivery['id']}")["status"]
        == "PICKING_UP",
        str(steps),
    )
    refused(
        "Driver cannot come back at once",
        leave(account, delivery), 409, "NEXT_ATTEMPT_TOO_EARLY",
    )

    move_back(delivery, "NEXT_ATTEMPT_AT", 30)
    go_to_pickup(account, delivery)
    move_back(delivery, "PICKUP_REACHED_AT", 10)
    incident = reported(account, "SENDER_UNAVAILABLE", delivery)
    steps = timeline(admin, incident, "DELIVERY_FAILED")
    check(
        "Second failure lets the system close the delivery",
        types(steps) == ["REPORTED", "ATTEMPTS_EXHAUSTED", "DELIVERY_FAILED"]
        and steps[1]["attempt"] == 2,
        str(steps),
    )
    closed_as_failed(client, account, delivery, [
        "DeliveryCreated", "DeliveryAssigned",
        "DeliveryPickupStarted", "DeliveryPickupReached",
        "DeliveryAttemptFailed",
        "DeliveryPickupStarted", "DeliveryPickupReached",
        "DeliveryAttemptFailed", "DeliveryFailed",
    ])
    availability(account, "AVAILABLE")


def return_after_absences(admin, client, account, depot):
    print("\n=== Two absences of the recipient, then the return ===\n")

    delivery = assigned(client, account, depot)
    collect(account, delivery)

    for attempt, decision in (
        (1, "ATTEMPT_RESCHEDULED"), (2, "RETURN_PLANNED"),
    ):
        go_to_recipient(account, delivery)
        move_back(delivery, "DROP_OFF_REACHED_AT", 10)
        incident = reported(account, "RECIPIENT_UNAVAILABLE", delivery)
        steps = timeline(admin, incident, decision)
        check(
            f"Absence {attempt} of the recipient: {decision}",
            steps[1]["attempt"] == attempt, str(steps),
        )
        if attempt == 1:
            move_back(delivery, "NEXT_ATTEMPT_AT", 30)

    route, stops = route_summary(account)
    check(
        "Parcel stays on board and the return is the next stop",
        route["load"]["parcelCount"] == 1
        and stops[-1] == ("RETURN", delivery["id"], "NEXT")
        and client.read(f"{DELIVERIES}/{delivery['id']}")["status"]
        == "IN_TRANSIT",
        str(route),
    )
    give_back(client, account, delivery, sender_codes=2)
    closed_as_failed(client, account, delivery, [
        "DeliveryCreated", "DeliveryAssigned",
        "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
        "DeliveryDropOffStarted", "DeliveryDropOffReached",
        "DeliveryAttemptFailed",
        "DeliveryDropOffStarted", "DeliveryDropOffReached",
        "DeliveryAttemptFailed", "DeliveryReturnRequired",
        "DeliveryReturnStarted", "DeliveryReturnReached",
        "DeliveryReturned", "DeliveryFailed",
    ])
    check(
        "Closure is written on the last incident",
        types(timeline(admin, incident, "DELIVERY_FAILED")) == [
            "REPORTED", "ATTEMPTS_EXHAUSTED", "RETURN_PLANNED",
            "DELIVERY_FAILED",
        ],
    )
    availability(account, "AVAILABLE")


def breakdown(admin, client, account, replacement, other_driver, depot):
    """Returns the delivery whose parcel is now with the other driver."""
    print("\n=== Breakdown with a parcel on board ===\n")

    delivery = assigned(client, account, depot)
    waiting = assigned(client, account, depot, LATER_STOPS)
    collect(account, delivery)
    # The only driver who can take over.
    start_shift(other_driver, replacement)

    pickup = account.read(mission_path(delivery))["pickup"]["address"]
    # A little further than the pickup, the last executed stop.
    place = pickup["latitude"] + 0.001, pickup["longitude"]
    batch = send_position(account, *place)
    status, answer = account.call("POST", TRACKING + "/me/positions", batch)
    check(
        "Position sent twice is kept once",
        status == 200 and (answer["accepted"], answer["duplicates"]) == (0, 1),
        f"HTTP {status} {answer}",
    )
    check(
        "Client follows the driver of the delivery",
        same_place(tracking(client, delivery, "ACTIVE"), *place),
    )
    current = followed(client, delivery, "ACTIVE", arrival=True)
    check(
        "Client knows the next stop, its arrival and the signal",
        current["nextStop"] == "DROP_OFF" and current["signal"] == "LIVE",
        str(current),
    )
    check(
        "Live stream gives the same delivery through the Gateway",
        first_event(client, f"/deliveries/{delivery['id']}/stream")
        ["estimatedArrivalAt"] is not None,
    )
    status, _ = client.call(
        "GET", f"{TRACKING}/drivers/{current_driver(account)}/tour"
    )
    check("Client cannot read the tour", status == 403, f"HTTP {status}")

    incident = reported(account, "VEHICLE_BREAKDOWN")
    check(
        "Breakdown concerns both deliveries and one parcel on board",
        {item["deliveryId"]: item["parcelOnBoard"]
         for item in incident["operations"]}
        == {delivery["id"]: True, waiting["id"]: False},
        str(incident),
    )
    availability(account, "OFFLINE")

    for item in (delivery, waiting):
        wait_until(
            "Other driver", ASSIGNMENT_TIMEOUT_SECONDS,
            lambda: replacement.call("GET", mission_path(item))[0] == 200,
        )

    check(
        "Position stays at the place of the breakdown",
        same_place(tracking(client, delivery, "INTERRUPTED"), *place),
    )
    check(
        "No arrival is announced during the breakdown",
        followed(client, delivery, "INTERRUPTED")["estimatedArrivalAt"] is None,
    )
    meeting = replacement.read(mission_path(delivery))["pickup"]["address"]
    check(
        "Drivers meet at the last recorded position",
        same_place(meeting, *place), str(meeting),
    )

    current = wait_scheduled(client, waiting)
    check(
        "Delivery not started has the new driver, without a transfer",
        current["assignment"]["driverId"] == other_driver["id"],
        str(current),
    )
    status, answer = cancel(client, current)
    check(
        "Client can still cancel it", status == 200, f"HTTP {status} {answer}",
    )
    wait_empty(DELIVERY_QUEUE)

    current = client.read(f"{DELIVERIES}/{delivery['id']}")
    check(
        "Parcel on board stays with the first driver",
        current["status"] == "IN_TRANSIT"
        and current["assignment"]["driverId"] != other_driver["id"]
        and route_summary(account)[0]["load"]["parcelCount"] == 1,
        str(current),
    )
    refused(
        "First driver cannot start another shift with the parcel",
        account.call("POST", DRIVERS + "/me/shift/start"),
        409, "PARCELS_AWAITING_TRANSFER",
    )

    # The drivers disagree: only the administrator is told.
    disagreement = reported(account, "HANDOVER_FAILED", delivery)
    wait_empty(DRIVER_QUEUE)
    wait_empty(DELIVERY_QUEUE)
    steps = admin.read(
        f"{DRIVERS}/incidents/{disagreement['id']}"
    )["timeline"]
    check(
        "Disagreement between the drivers decides nothing",
        types(steps) == ["REPORTED"]
        and client.read(f"{DELIVERIES}/{delivery['id']}")["version"]
        == current["version"],
        str(steps),
    )

    path = f"{TRANSFERS}/{delivery['id']}"
    refused(
        "Receipt is refused before the handover",
        replacement.call("POST", path + "/confirm-receipt"),
        409, "HANDOVER_NOT_CONFIRMED",
    )
    step(account, path + "/confirm-handover")
    check(
        "Handover alone does not move the parcel",
        route_summary(account)[0]["load"]["parcelCount"] == 1,
    )
    refused(
        "Receipt is refused before the updated route is acknowledged",
        replacement.call("POST", path + "/confirm-receipt"),
        409, "ROUTE_UPDATE_NOT_ACKNOWLEDGED",
    )
    step(replacement, mission_path(delivery) + "/acknowledge")
    step(replacement, path + "/confirm-receipt")

    def resumed():
        latest = client.read(f"{DELIVERIES}/{delivery['id']}")
        same = latest["assignment"]["driverId"] == other_driver["id"]
        return latest if same else None

    current = wait_until("Resumption", ASSIGNMENT_TIMEOUT_SECONDS, resumed)
    wait_until(
        "Resumption of the transfer", ASSIGNMENT_TIMEOUT_SECONDS,
        lambda: step(replacement, path + "/confirm-receipt")["resumedAt"],
    )
    check(
        "Both confirmations move the parcel and resume the delivery",
        current["status"] == "IN_TRANSIT"
        and route_summary(replacement)[0]["load"]["parcelCount"] == 1,
        str(current),
    )
    place = place[0] + 0.001, place[1]
    send_position(replacement, *place)
    check(
        "Tracking resumes with the other driver",
        same_place(tracking(client, delivery, "ACTIVE"), *place),
    )
    check(
        "Estimated arrival comes back with the other driver",
        followed(client, delivery, "ACTIVE", arrival=True)["nextStop"]
        == "DROP_OFF",
    )
    steps = types(timeline(admin, incident, "RECEIPT_CONFIRMED"))
    check(
        "Timeline has the reassignment and the transfer",
        steps[0] == "REPORTED" and sorted(steps[1:]) == sorted([
            "REASSIGNED", "TRANSFER_OPENED", "TRANSFER_ASSIGNED",
            "HANDOVER_CONFIRMED", "RECEIPT_CONFIRMED",
        ]),
        str(steps),
    )
    status, profile = account.call("POST", DRIVERS + "/me/shift/start")
    check(
        "First driver can work again",
        status == 200 and profile["availability"] == "AVAILABLE",
        f"HTTP {status} {profile}",
    )

    return delivery


def refusal(admin, client, account, first, delivery):
    print("\n=== Refusal after the transfer ===\n")

    refused(
        "First driver cannot report on this delivery any more",
        report(first, "PARCEL_REFUSED", delivery), 409, "MISSION_REMOVED",
    )
    refused(
        "Refusal cannot be reported before the arrival",
        report(account, "PARCEL_REFUSED", delivery),
        409, "DRIVER_NOT_ARRIVED",
    )
    go_to_recipient(account, delivery)
    incident = reported(account, "PARCEL_REFUSED", delivery)
    steps = timeline(admin, incident, "RETURN_PLANNED")
    check(
        "Refusal plans the return without another attempt",
        types(steps) == ["REPORTED", "RETURN_PLANNED"], str(steps),
    )
    give_back(client, account, delivery, sender_codes=2)
    closed_as_failed(client, account, delivery, [
        "DeliveryCreated", "DeliveryAssigned",
        "DeliveryPickupStarted", "DeliveryPickupReached", "DeliveryCollected",
        "DeliveryInterrupted", "DeliveryResumed",
        "DeliveryDropOffStarted", "DeliveryDropOffReached",
        "DeliveryReturnRequired",
        "DeliveryReturnStarted", "DeliveryReturnReached",
        "DeliveryReturned", "DeliveryFailed",
    ])
    availability(account, "AVAILABLE")


def supervision(admin, client, account, delivery):
    print("\n=== Supervision ===\n")

    found = admin.read(f"{DRIVERS}/incidents?deliveryId={delivery['id']}")
    check(
        "Administrator reads every incident of the delivery, newest first",
        [item["reason"] for item in found["content"]] == [
            "PARCEL_REFUSED", "HANDOVER_FAILED", "VEHICLE_BREAKDOWN",
        ],
        str(found),
    )
    check(
        "Tracking ends with the delivery",
        tracking(client, delivery, "ENDED") is None,
    )
    status, _ = account.call("GET", DRIVERS + "/incidents")
    check("Driver cannot read them", status == 403, f"HTTP {status}")
    delayed = admin.read(DRIVERS + "/delayed-returns")
    check("No return is delayed", delayed == [], str(delayed))


def run():
    if too_late(DAY_MARGIN_MINUTES):
        # Shown as a warning by GitHub.
        print("::warning::Incidents journey not run: too close to midnight UTC")
        return

    for service in (
        "oracle-db", "delivery-service", "driver-service", "tracking-service",
    ):
        container(service)

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    admin = User(metadata, "admin1")
    client = User(metadata, "client1")
    wait_for_routes(admin)

    depot = free_depot(admin)
    first_driver, first = create_driver(metadata, admin, depot)
    start_shift(first_driver, first)

    failure_before_collection(admin, client, first, depot)
    return_after_absences(admin, client, first, depot)

    second_driver, second = create_driver(metadata, admin, depot)
    delivery = breakdown(admin, client, first, second, second_driver, depot)
    refusal(admin, client, second, first, delivery)
    supervision(admin, client, second, delivery)

    # The depot is free for the next test.
    for account in (first, second):
        step(account, DRIVERS + "/me/shift/end")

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

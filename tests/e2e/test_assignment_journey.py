"""End-to-end test of the assignment (EPIC-03), with the real services.

A driver is created, starts a shift, receives and acknowledges a delivery,
then the client cancels it. No browser is needed: the script submits the
Keycloak forms, including the one of the invitation.
"""
import html
import json
import os
import re
import secrets
import sys
import time

from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen
from uuid import uuid4

# Reuse the sign-in without a browser, which also gives access to
# tests/delivery and tests/oidc.
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "admin"))

from test_admin_deliveries import (  # noqa: E402
    PASSWORDS,
    USERS,
    Browser,
    build_order,
    client_token,
)
from test_delivery_infrastructure import GATEWAY  # noqa: E402
from test_pkce import ISSUER, get_json, require  # noqa: E402


DELIVERIES = "/api/deliveries"
DRIVERS = "/api/drivers"
MAILPIT = "http://localhost:8025"

# A delivery without a driver is tried again each minute.
ASSIGNMENT_TIMEOUT_SECONDS = 150
# The Gateway reads the Eureka registry periodically.
ROUTES_TIMEOUT_SECONDS = 180
# Shorter than the five minutes of an access token.
TOKEN_SECONDS = 180

# Depot: (pickup city, drop-off city)
TRIPS = {
    "RABAT": ("Rabat", "Salé"),
    "SALE": ("Salé", "Rabat"),
    "TEMARA": ("Témara", "Rabat"),
}

EXPECTED_CHECKS = 25

passed = 0


def check(label, condition, details=""):
    global passed

    require(condition, f"{label} {details}".strip())
    passed += 1
    print(f"[PASS] {label}", flush=True)


# ==================================================
# API
# ==================================================

class User:
    """Calls the Gateway for one user, and signs in again when needed."""

    def __init__(self, metadata, username):
        self.metadata = metadata
        self.username = username
        self.token = None
        self.expires_at = 0

    def call(self, method, path, body=None, key=None):
        """Returns the HTTP status and the JSON body."""
        if time.monotonic() > self.expires_at:
            self.token = client_token(self.metadata, self.username)
            self.expires_at = time.monotonic() + TOKEN_SECONDS

        headers = {"Authorization": "Bearer " + self.token}

        if body is not None:
            headers["Content-Type"] = "application/json"

        if key is not None:
            headers["Idempotency-Key"] = str(key)

        request = Request(
            GATEWAY + path,
            data=None if body is None else json.dumps(body).encode(),
            headers=headers,
            method=method,
        )

        try:
            with urlopen(request, timeout=60) as response:
                return response.status, json.loads(response.read() or b"{}")

        except HTTPError as error:
            raw = error.read()

            try:
                return error.code, json.loads(raw or b"{}")
            except ValueError:
                return error.code, {}

    def read(self, path):
        status, body = self.call("GET", path)
        require(status == 200, f"GET {path}: HTTP {status} {body}")

        return body


def wait_until(label, timeout, attempt):
    """Repeats the attempt until it returns a value."""
    deadline = time.monotonic() + timeout

    while True:
        result = attempt()

        if result:
            return result

        require(
            time.monotonic() < deadline,
            f"{label}: nothing after {timeout} seconds",
        )
        time.sleep(2)


def wait_for_routes(admin):
    def ready():
        return all(
            admin.call("GET", path)[0] == 200
            for path in (DRIVERS + "/depots", DELIVERIES + "?size=1")
        )

    wait_until("Gateway routes", ROUTES_TIMEOUT_SECONDS, ready)


# ==================================================
# LOCAL DATA
# ==================================================

def plain(city):
    return city.lower().replace("é", "e")


def free_depot(admin):
    """Chooses a depot where the new driver is the only possible choice.

    On a database already in use, another driver could receive the delivery
    of the test, and the driver of the test could receive a real one.
    """
    busy = {
        driver["depot"]["code"]
        for availability in ("AVAILABLE", "BUSY")
        for driver in admin.read(
            f"{DRIVERS}?availability={availability}&size=100"
        )["content"]
    }
    waiting = {
        plain(delivery["pickupCity"])
        for delivery in admin.read(DRIVERS + "/unassigned-deliveries")
        if not delivery["pickupMissed"]
    }

    for depot, (city, _) in TRIPS.items():
        if depot not in busy and plain(city) not in waiting:
            return depot

    raise RuntimeError(
        "No free depot: end the shift of the other drivers and cancel the "
        "deliveries without a driver, then run the test again"
    )


# ==================================================
# DRIVER ACCOUNT
# ==================================================

def find_invitation(email):
    """Returns the link of the invitation received by Mailpit."""
    messages = get_json(
        f"{MAILPIT}/api/v1/search?" + urlencode({"query": f"to:{email}"})
    )["messages"]

    if not messages:
        return None

    text = get_json(f"{MAILPIT}/api/v1/message/{messages[0]['ID']}")["Text"]
    link = re.search(
        re.escape(ISSUER) + r"/login-actions/action-token\S+", text
    )
    require(link, "The invitation contains no link")

    return link.group(0)


def choose_password(link, password):
    """Submits the pages of the invitation, like the driver."""
    browser = Browser()
    _, page = browser.open(link)

    form = r'<form[^>]*id="kc-passwd-update-form"[^>]*action="([^"]+)"'

    if not re.search(form, page):
        proceed = re.search(
            r'href="([^"]*/login-actions/action-token[^"]*)"', page
        )
        require(proceed, "Keycloak invitation page not found")
        _, page = browser.open(html.unescape(proceed.group(1)))

    action = re.search(form, page)
    require(action, "Keycloak password form not found")

    _, page = browser.open(
        html.unescape(action.group(1)),
        {"password-new": password, "password-confirm": password},
    )
    require(
        not re.search(form, page), "Keycloak refused the new password"
    )


def create_driver(metadata, admin, depot):
    """Creates a driver who has chosen a password."""
    suffix = str(int(time.time()))
    email = f"driver.e2e.{suffix}@logiflow.test"

    status, driver = admin.call("POST", DRIVERS, {
        "firstName": "Nadia",
        "lastName": "Test",
        "email": email,
        "phoneNumber": "+212600000005",
        "depotCode": depot,
        "vehicle": {
            "type": "CAR",
            "brand": "Renault",
            "model": "Kangoo",
            "registrationNumber": "E-" + suffix,
        },
    })
    check(
        "Administrator creates the driver",
        status == 201 and driver["accountStatus"] == "SENT"
        and driver["availability"] == "OFFLINE",
        f"HTTP {status} {driver}",
    )

    link = wait_until("Invitation", 30, lambda: find_invitation(email))
    password = secrets.token_urlsafe(24)
    choose_password(link, password)
    check("Driver chooses a password from the invitation", True)

    # The username in Keycloak is the ID of the driver.
    username = driver["id"]
    USERS[username] = "DRIVER"
    # A test with several drivers signs each of them in again.
    PASSWORDS[username] = f"E2E_DRIVER_PASSWORD_{suffix}"
    os.environ[PASSWORDS[username]] = password

    return driver, User(metadata, username)


# ==================================================
# JOURNEY
# ==================================================

def start_shift(driver, account):
    status, profile = account.call("GET", DRIVERS + "/me")
    check(
        "First access activates the account",
        status == 200 and profile["id"] == driver["id"]
        and profile["accountStatus"] == "ACTIVE",
        f"HTTP {status} {profile}",
    )

    status, started = account.call("POST", DRIVERS + "/me/shift/start")
    check(
        "Driver starts the shift",
        status == 200 and started["availability"] == "AVAILABLE"
        and started["shiftStartedAt"],
        f"HTTP {status} {started}",
    )
    check(
        "Driver has no mission yet",
        account.read(DRIVERS + "/me/missions") == [],
    )


def create_delivery(client, depot):
    run_id = uuid4().hex[:12]
    body = build_order(run_id, *TRIPS[depot], "DOCUMENTS")

    status, quote = client.call("POST", DELIVERIES + "/quote", body)
    check("Client receives a quote", status == 200, f"HTTP {status} {quote}")

    body["quoteId"] = quote["quoteId"]
    key = uuid4()
    status, created = client.call("POST", DELIVERIES, body, key)
    check(
        "Client creates the delivery",
        status == 201 and created["status"] == "REQUESTED"
        and created["version"] == 1,
        f"HTTP {status} {created}",
    )

    return created, lambda: client.call("POST", DELIVERIES, body, key)


def check_assignment(admin, client, account, driver, created, repeat):
    path = f"{DELIVERIES}/{created['id']}"
    mission_path = f"{DRIVERS}/me/missions/{created['id']}"

    def scheduled():
        delivery = client.read(path)
        return delivery if delivery["status"] == "SCHEDULED" else None

    delivery = wait_until(
        "Assignment", ASSIGNMENT_TIMEOUT_SECONDS, scheduled
    )
    check(
        "Delivery is scheduled with the driver on shift",
        delivery["assignment"]["driverId"] == driver["id"]
        and delivery["version"] == 2,
        str(delivery),
    )
    check(
        "Client sees the contact of the driver",
        delivery.get("driver") == {
            "name": "Nadia T.",
            "phoneNumber": "+212600000005",
            "vehicle": "Renault Kangoo",
        },
        str(delivery.get("driver")),
    )

    def received():
        status, mission = account.call("GET", mission_path)
        return mission if status == 200 else None

    mission = wait_until("Mission", ASSIGNMENT_TIMEOUT_SECONDS, received)
    check(
        "Driver receives the mission",
        mission["status"] == "ASSIGNED"
        and mission["reference"] == created["reference"]
        and mission["acknowledgedAt"] is None,
        str(mission),
    )

    route = account.read(DRIVERS + "/me/route")
    check(
        "Route has the pickup, then the drop-off",
        [(stop["type"], stop["deliveryId"]) for stop in route["stops"]]
        == [("PICKUP", created["id"]), ("DROP_OFF", created["id"])]
        and route["reference"] == mission["route"]["reference"],
        str(route),
    )

    seen = admin.read(path)
    route_id = seen["assignment"]["routeId"]
    check(
        "Administrator sees the same driver and route",
        seen["driver"]["name"] == "Nadia Test"
        and admin.read(f"{DRIVERS}/routes/{route_id}")["reference"]
        == route["reference"],
        str(seen),
    )

    status, repeated = repeat()
    check(
        "Repeated creation adds no delivery and no mission",
        status == 201 and repeated["id"] == created["id"]
        and len(account.read(DRIVERS + "/me/missions")) == 1,
        f"HTTP {status} {repeated}",
    )

    return delivery, route


def check_refusals(client, account, delivery):
    path = f"{DELIVERIES}/{delivery['id']}"

    status, _ = client.call("GET", DRIVERS + "/me/missions")
    check("Client cannot read missions", status == 403, f"HTTP {status}")

    status, _ = account.call("GET", path)
    check("Driver cannot read the delivery", status == 403, f"HTTP {status}")


def acknowledge(client, account, delivery):
    path = f"{DRIVERS}/me/missions/{delivery['id']}/acknowledge"

    status, mission = account.call("POST", path)
    check(
        "Driver acknowledges the mission",
        status == 200 and mission["status"] == "ACKNOWLEDGED"
        and mission["acknowledgedAt"],
        f"HTTP {status} {mission}",
    )

    status, repeated = account.call("POST", path)
    check(
        "Repeated acknowledgement keeps the first time",
        status == 200 and repeated == mission,
        f"HTTP {status} {repeated}",
    )

    current = client.read(f"{DELIVERIES}/{delivery['id']}")
    check(
        "Delivery stays scheduled after the acknowledgement",
        (current["status"], current["version"]) == ("SCHEDULED", 2),
        str(current),
    )

    return mission


def cancel(client, account, delivery, mission, route):
    path = f"{DELIVERIES}/{delivery['id']}"
    body = {
        "expectedVersion": delivery["version"],
        "reason": "CHANGE_OF_PLANS",
        "comment": None,
    }
    key = uuid4()

    status, cancelled = client.call("POST", path + "/cancel", body, key)
    check(
        "Client cancels the scheduled delivery",
        status == 200 and cancelled["status"] == "CANCELLED"
        and cancelled["version"] == 3 and "assignment" not in cancelled,
        f"HTTP {status} {cancelled}",
    )

    status, repeated = client.call("POST", path + "/cancel", body, key)
    check(
        "Repeated cancellation gives the same answer",
        status == 200 and repeated == cancelled,
        f"HTTP {status} {repeated}",
    )

    mission_path = f"{DRIVERS}/me/missions/{delivery['id']}"

    def removed():
        current = account.read(mission_path)
        return current if current["removedAt"] else None

    current = wait_until("Removal", ASSIGNMENT_TIMEOUT_SECONDS, removed)
    check(
        "Mission is cancelled and keeps its acknowledgement",
        current["status"] == "CANCELLED"
        and current["acknowledgedAt"] == mission["acknowledgedAt"],
        str(current),
    )

    updated = account.read(f"{DRIVERS}/me/routes/{route['reference']}")
    status, answer = account.call("GET", DRIVERS + "/me/route")
    check(
        "Route has no stop left",
        updated["stops"] == [] and updated["version"] > route["version"]
        and (status, answer.get("code")) == (404, "ROUTE_NOT_FOUND"),
        f"HTTP {status} {updated}",
    )

    status, answer = account.call("POST", mission_path + "/acknowledge")
    check(
        "Cancelled mission cannot be acknowledged",
        (status, answer.get("code")) == (409, "MISSION_REMOVED"),
        f"HTTP {status} {answer}",
    )

    events = client.read(path + "/history")["events"]
    check(
        "History has one event for each step",
        [(event["version"], event["type"]) for event in events] == [
            (3, "DeliveryCancelled"),
            (2, "DeliveryAssigned"),
            (1, "DeliveryCreated"),
        ],
        str(events),
    )


def end_shift(account):
    status, ended = account.call("POST", DRIVERS + "/me/shift/end")
    check(
        "Driver ends the shift",
        status == 200 and ended["availability"] == "OFFLINE",
        f"HTTP {status} {ended}",
    )


def clean_up(client, account, created):
    """After a failure, leaves no active delivery and no driver on shift."""
    try:
        if created is not None:
            path = f"{DELIVERIES}/{created['id']}"
            current = client.read(path)

            if current["status"] != "CANCELLED":
                client.call("POST", path + "/cancel", {
                    "expectedVersion": current["version"],
                    "reason": "CHANGE_OF_PLANS",
                    "comment": None,
                }, uuid4())

        account.call("POST", DRIVERS + "/me/shift/end")

    except (RuntimeError, OSError, ValueError, KeyError) as error:
        print(f"[WARN] Clean-up not complete: {error}")


def run():
    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    admin = User(metadata, "admin1")
    client = User(metadata, "client1")

    wait_for_routes(admin)

    depot = free_depot(admin)
    print(f"Depot of the test: {depot}\n")

    driver, account = create_driver(metadata, admin, depot)
    created = None

    try:
        start_shift(driver, account)
        created, repeat = create_delivery(client, depot)
        delivery, route = check_assignment(
            admin, client, account, driver, created, repeat
        )
        check_refusals(client, account, delivery)
        mission = acknowledge(client, account, delivery)
        cancel(client, account, delivery, mission, route)
        end_shift(account)

    except BaseException:
        clean_up(client, account, created)
        raise

    require(passed == EXPECTED_CHECKS, f"Unexpected number of checks: {passed}")
    print(f"\nALL TESTS PASSED: {passed}/{EXPECTED_CHECKS}")


if __name__ == "__main__":

    try:
        run()

    except (RuntimeError, OSError, ValueError, KeyError) as error:
        raise SystemExit(f"[FAIL] {type(error).__name__}: {error}")

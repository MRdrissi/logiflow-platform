import json
import sys
import time

from http.server import HTTPServer
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

# Reuse the HTTP and login helpers of tests/delivery.
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "delivery"))

from test_delivery_infrastructure import (  # noqa: E402
    GATEWAY,
    ISSUER,
    CallbackHandler,
    get_json,
    login,
    logout,
    request,
    require,
)
from test_driver_infrastructure import wait_for_route  # noqa: E402


DRIVERS = GATEWAY + "/api/drivers"
MAILPIT = "http://localhost:8025"

EXPECTED_CHECKS = 8


def post(url, token, body=None, method="POST"):

    data = b"" if body is None else json.dumps(body).encode()

    headers = {
        "Authorization": "Bearer " + token,
        "Content-Type": "application/json",
    }

    try:
        with urlopen(Request(url, data=data, headers=headers, method=method),
                     timeout=60) as response:
            return response.status, json.loads(response.read())

    except HTTPError as error:
        return error.code, json.loads(error.read() or b"{}")


def passed(label, detail):
    print(f"[PASS] {label:48} | {detail}")


def count_emails(address):

    status, _, raw = request(f"{MAILPIT}/api/v1/search?query=to:{address}")

    require(status == 200, "Mailpit is not available")

    return len(json.loads(raw)["messages"])


def run_checks(token):

    print("\n=== DRIVER INVITATION ===\n")

    wait_for_route(token)

    status, _, raw = request(DRIVERS + "/depots", token)
    require(status == 200, f"Depots: HTTP {status}")
    codes = [depot["code"] for depot in json.loads(raw)]
    require(codes == ["RABAT", "SALE", "TEMARA"], f"Unexpected depots {codes}")
    passed("Depots", ", ".join(codes))

    # A new driver for each run.
    suffix = str(int(time.time()))
    email = f"driver.{suffix}@logiflow.test"

    body = {
        "firstName": "Youssef",
        "lastName": "Test",
        "email": email,
        "phoneNumber": "+212600000003",
        "depotCode": "RABAT",
        "vehicle": {
            "type": "CAR",
            "brand": "Renault",
            "model": "Kangoo",
            "registrationNumber": "T-" + suffix,
        },
    }

    # client1 exists in Keycloak only. The creation below uses the same
    # registration number, so it succeeds only if this profile was removed.
    status, error = post(DRIVERS, token, body | {"email": "client1@logiflow.test"})
    require((status, error.get("code")) == (409, "EMAIL_ALREADY_USED"),
            f"Keycloak email: HTTP {status} "
            f"{error.get('code') or error.get('accountStatus')}")
    passed("Email of an existing Keycloak user refused", "HTTP 409")

    status, driver = post(DRIVERS, token, body)
    require(status == 201, f"Creation: HTTP {status} {driver.get('code')}")
    require(driver["accountStatus"] == "SENT",
            f"Invitation not sent: {driver['accountStatus']}")
    passed("Driver created and invited", "HTTP 201, SENT")

    require(count_emails(email) == 1, "Invitation not received in Mailpit")
    passed("Invitation received in Mailpit", email)

    status, error = post(DRIVERS, token, body)
    require((status, error.get("code")) == (409, "EMAIL_ALREADY_USED"),
            f"Duplicate email: HTTP {status} {error.get('code')}")
    passed("Duplicate email refused", "HTTP 409")

    status, driver = post(f"{DRIVERS}/{driver['id']}/invitation", token)
    require(status == 200 and count_emails(email) == 2,
            f"Second invitation: HTTP {status}")
    passed("Invitation sent again", "HTTP 200")

    # The old invitation went to the wrong address: a new one must follow.
    new_email = f"driver.new.{suffix}@logiflow.test"
    change = body | {"expectedVersion": 1, "email": new_email, "depotCode": "SALE"}
    url = f"{DRIVERS}/{driver['id']}"

    status, updated = post(url, token, change, "PUT")
    require(status == 200, f"Update: HTTP {status} {updated.get('code')}")
    require((updated["version"], updated["depot"]["code"], updated["accountStatus"])
            == (2, "SALE", "SENT"), "Unexpected updated driver")
    require(count_emails(new_email) == 1, "New address not invited")
    passed("Driver updated, new address invited", "HTTP 200, version 2")

    status, error = post(url, token, change, "PUT")
    require((status, error.get("code")) == (409, "VERSION_CONFLICT"),
            f"Old version: HTTP {status} {error.get('code')}")
    passed("Old version refused", "HTTP 409")

    return 8


def run():

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")

    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:

        tokens = login(server, metadata, "admin1")
        checks = run_checks(tokens["access_token"])
        logout(server, metadata, tokens, "admin1")

    require(checks == EXPECTED_CHECKS, "Unexpected number of checks")

    print("\n" + "=" * 55)
    print(f"ALL TESTS PASSED: {checks}/{EXPECTED_CHECKS}")
    print("=" * 55)
    print(f"\nOpen the invitation in {MAILPIT}")


if __name__ == "__main__":

    try:
        run()

    except (RuntimeError, OSError, ValueError, KeyError) as error:
        raise SystemExit(f"[FAIL] {error}")

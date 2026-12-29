import json
import time

from http.server import HTTPServer
from urllib.parse import urlencode

# Also makes the helpers of tests/delivery and tests/oidc available.
from test_driver_infrastructure import wait_for_route
from test_driver_invitation import DRIVERS, MAILPIT, passed, post

from test_delivery_infrastructure import (
    ISSUER,
    CallbackHandler,
    authorize,
    exchange_code,
    get_json,
    login,
    logout,
    request,
    require,
)


EXPECTED_CHECKS = 10


def get(url, token):

    status, _, raw = request(url, token)

    return status, json.loads(raw or b"{}")


def check_admin(token):

    print("\n=== admin1 (ADMIN) ===\n")

    wait_for_route(token)

    # A new driver for each run: the suffix makes the search exact.
    suffix = str(int(time.time()))

    status, driver = post(DRIVERS, token, {
        "firstName": "Hélène",
        "lastName": "Test " + suffix,
        "email": f"driver.{suffix}@logiflow.test",
        "phoneNumber": "+212600000003",
        "depotCode": "TEMARA",
        "vehicle": {
            "type": "CAR",
            "brand": "Renault",
            "model": "Kangoo",
            "registrationNumber": "T-" + suffix,
        },
    })
    require(status == 201 and driver["accountStatus"] == "SENT",
            f"Creation: HTTP {status} "
            f"{driver.get('code') or driver.get('accountStatus')}")
    passed("Driver created and invited", "HTTP 201, SENT")

    search = {"search": "helene test " + suffix, "accountStatus": "SENT"}
    status, page = get(DRIVERS + "?" + urlencode(search), token)
    require(status == 200 and page["totalElements"] == 1
            and page["content"][0]["id"] == driver["id"],
            f"Search: HTTP {status} {page.get('totalElements')}")
    passed("Search without accents, status filter", "1 driver")

    search["accountStatus"] = "ACTIVE"
    status, page = get(DRIVERS + "?" + urlencode(search), token)
    require(status == 200 and page["totalElements"] == 0 and page["content"] == [],
            f"Filter: HTTP {status} {page.get('totalElements')}")
    passed("Other status filter", "0 drivers")

    status, detail = get(f"{DRIVERS}/{driver['id']}", token)
    require(status == 200 and detail == driver, f"Details: HTTP {status}")
    passed("Driver details", "HTTP 200")

    return driver


def check_driver(token, driver):

    print(f"\n=== {driver['email']} (DRIVER) ===\n")

    status, profile = get(DRIVERS + "/me", token)
    require(status == 200 and profile["id"] == driver["id"],
            f"Own profile: HTTP {status} {profile.get('code')}")
    require((profile["accountStatus"], profile["version"]) == ("ACTIVE", 1),
            f"Unexpected status {profile['accountStatus']}")
    passed("Own profile, account activated", "HTTP 200, ACTIVE")

    shift = DRIVERS + "/me/shift"

    status, started = post(shift + "/start", token)
    require(status == 200 and started["availability"] == "AVAILABLE"
            and started["shiftStartedAt"],
            f"Start of shift: HTTP {status} {started.get('code')}")
    passed("Shift started", "HTTP 200, AVAILABLE")

    status, repeated = post(shift + "/start", token)
    require(status == 200 and repeated == started,
            f"Repeated start: HTTP {status}")
    passed("Repeated start changes nothing", "HTTP 200, same time")

    status, ended = post(shift + "/end", token)
    require(status == 200 and ended["availability"] == "OFFLINE"
            and ended["shiftStartedAt"] is None,
            f"End of shift: HTTP {status} {ended.get('code')}")
    passed("Shift ended", "HTTP 200, OFFLINE")

    status, _ = get(DRIVERS, token)
    require(status == 403, f"List: HTTP {status}")
    passed("Driver list refused", "HTTP 403")

    status, _ = get(f"{DRIVERS}/{driver['id']}", token)
    require(status == 403, f"Details: HTTP {status}")
    passed("Driver details refused", "HTTP 403")


def run():

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")

    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:

        tokens = login(server, metadata, "admin1")
        driver = check_admin(tokens["access_token"])
        logout(server, metadata, tokens, "admin1")

        print(f"\nOpen the invitation of {driver['email']} in {MAILPIT}")
        input("Choose a password, then press Enter here... ")

        print(f"\nPlease authenticate as: {driver['email']}")
        code, verifier, _ = authorize(server, metadata, driver["email"])
        status, tokens = exchange_code(metadata, code, verifier)
        require(status == 200, "Token exchange failed")

        check_driver(tokens["access_token"], driver)
        logout(server, metadata, tokens, driver["email"])

    print("\n" + "=" * 55)
    print(f"ALL TESTS PASSED: {EXPECTED_CHECKS}/{EXPECTED_CHECKS}")
    print("=" * 55)


if __name__ == "__main__":

    try:
        run()

    except (RuntimeError, OSError, ValueError, KeyError) as error:
        raise SystemExit(f"[FAIL] {error}")

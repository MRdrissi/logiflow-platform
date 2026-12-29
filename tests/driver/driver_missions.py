"""Manual check of the assignment, until the mobile application shows the shift and the missions.

python -B tests/driver/driver_missions.py start driver@example.com   -> start the shift
python -B tests/driver/driver_missions.py show driver@example.com    -> show the missions and the route

Stop Flutter first: the sign-in uses port 6062.
"""
import base64
import json
import sys

from http.server import HTTPServer

# Also makes the helpers of tests/delivery and tests/oidc available.
from test_driver_infrastructure import wait_for_route
from test_driver_invitation import DRIVERS, post

from test_delivery_infrastructure import (
    ISSUER,
    CallbackHandler,
    authorize,
    exchange_code,
    get_json,
    logout,
    request,
    require,
)


def get(path, token):
    status, _, raw = request(DRIVERS + path, token)
    return status, json.loads(raw or b"{}")


def start(token):
    status, driver = post(DRIVERS + "/me/shift/start", token)
    require(status == 200, f"Start of shift: HTTP {status} {driver.get('code')}")
    print(f"[OK] {driver['firstName']} {driver['lastName']}: {driver['availability']}, "
          f"depot {driver['depot']['city']}")


def show(token):
    status, missions = get("/me/missions", token)
    require(status == 200, f"Missions: HTTP {status}")
    print(f"\nMissions: {len(missions)}")
    print(json.dumps(missions, indent=2, ensure_ascii=False))

    status, route = get("/me/route", token)
    if status == 404 and route.get("code") == "ROUTE_NOT_FOUND":
        print("\nRoute: none planned")
        return
    require(status == 200, f"Route: HTTP {status}")
    print(f"\nRoute {route['reference']}, version {route['version']}")
    for stop in route["stops"]:
        print(f"  {stop['rank']}. {stop['type']:8} {stop['status']:9} "
              f"{stop['deliveryReference']}  {stop['address']['city']}")


def check_account(token, email):
    payload = token.split(".")[1]
    claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
    actual = claims.get("email") or claims.get("preferred_username")
    require(str(actual).lower() == email.lower(),
            f"Signed in as {actual} instead of {email}: run the command again")


def run(action, email):
    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:
        print(f"\nPlease authenticate as: {email}")
        code, verifier, _ = authorize(server, metadata, email)
        status, tokens = exchange_code(metadata, code, verifier)
        require(status == 200, "Token exchange failed")
        try:
            check_account(tokens["access_token"], email)
            wait_for_route(tokens["access_token"])
            action(tokens["access_token"])
        finally:
            logout(server, metadata, tokens, email)


if __name__ == "__main__":
    actions = {"start": start, "show": show}
    if len(sys.argv) != 3 or sys.argv[1] not in actions:
        raise SystemExit(__doc__)
    try:
        run(actions[sys.argv[1]], sys.argv[2])
    except (RuntimeError, OSError, ValueError, KeyError) as error:
        raise SystemExit(f"[FAIL] {error}")

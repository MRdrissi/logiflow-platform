import json
import sys
import time

from http.server import HTTPServer
from pathlib import Path

# Reuse the HTTP, Eureka and login helpers of tests/delivery.
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "delivery"))

from test_delivery_infrastructure import (  # noqa: E402
    GATEWAY,
    ISSUER,
    ROUTE_TIMEOUT_SECONDS,
    CallbackHandler,
    check,
    eureka_instances,
    get_json,
    login,
    logout,
    request,
    require,
)


DRIVER_SERVICE = "http://localhost:6066"

ADMIN_ENDPOINT = "/api/drivers/discovery/test"
DRIVER_ENDPOINT = "/api/drivers/me"

EXPECTED_BODY = {"service": "driver-service", "status": "OK"}

EXPECTED_CHECKS = 10


def test_infrastructure():

    print("\n=== INFRASTRUCTURE ===\n")

    # The health indicator includes the Oracle DataSource.
    status, _, raw = request(DRIVER_SERVICE + "/actuator/health")

    require(
        status == 200 and json.loads(raw).get("status") == "UP",
        "Driver Service is not healthy",
    )

    print(f"[PASS] {'Driver Service health (Oracle included)':48} | HTTP {status}")

    for instance in eureka_instances("DRIVER-SERVICE"):

        metadata = instance.get("metadata", {})

        require(
            instance["status"] == "UP"
            and metadata.get("gateway-public") == "true"
            and metadata.get("gateway-path") == "/api/drivers/**",
            "Unexpected Driver Service registration",
        )

    print(f"[PASS] {'Eureka registration and routing metadata':48} | UP")

    check("Gateway | no token", GATEWAY + ADMIN_ENDPOINT, None, 401)
    check("Service | no token", DRIVER_SERVICE + ADMIN_ENDPOINT, None, 401)

    return 4


def wait_for_route(token):

    # The Gateway refreshes its Eureka registry periodically.
    deadline = time.monotonic() + ROUTE_TIMEOUT_SECONDS

    while request(GATEWAY + ADMIN_ENDPOINT, token)[0] == 404:

        require(
            time.monotonic() < deadline,
            "Gateway route to driver-service not available",
        )

        time.sleep(5)


def test_admin(server, metadata):

    tokens = login(server, metadata, "admin1")
    token = tokens["access_token"]

    print("\n=== admin1 (ADMIN) ===\n")

    wait_for_route(token)

    check("Gateway | driver management", GATEWAY + ADMIN_ENDPOINT,
          token, 200, EXPECTED_BODY)
    check("Gateway | driver profile", GATEWAY + DRIVER_ENDPOINT, token, 403)
    check("Service | driver profile", DRIVER_SERVICE + DRIVER_ENDPOINT,
          token, 403)

    logout(server, metadata, tokens, "admin1")

    return 3


def test_driver(server, metadata):

    tokens = login(server, metadata, "driver1")
    token = tokens["access_token"]

    print("\n=== driver1 (DRIVER) ===\n")

    check("Gateway | driver management", GATEWAY + ADMIN_ENDPOINT, token, 403)
    check("Service | driver management", DRIVER_SERVICE + ADMIN_ENDPOINT,
          token, 403)

    # The role is accepted. The profile itself is added in ST-03-02-05.
    check("Gateway | own profile, not implemented", GATEWAY + DRIVER_ENDPOINT,
          token, 404)

    logout(server, metadata, tokens, "driver1")

    return 3


def run():

    passed = test_infrastructure()

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")

    require(metadata["issuer"] == ISSUER, "OIDC discovery mismatch")

    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:
        passed += test_admin(server, metadata)
        passed += test_driver(server, metadata)

    require(
        passed == EXPECTED_CHECKS,
        f"Expected {EXPECTED_CHECKS} checks, got {passed}",
    )

    print("\n" + "=" * 55)
    print(f"ALL TESTS PASSED: {passed}/{EXPECTED_CHECKS}")
    print("=" * 55)


if __name__ == "__main__":

    try:
        run()

    except (RuntimeError, OSError, ValueError, KeyError) as error:
        raise SystemExit(f"[FAIL] {error}")

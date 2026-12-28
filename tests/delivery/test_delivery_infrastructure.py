import json
import sys
import time

from http.server import HTTPServer
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

# Reuse the OIDC helpers of tests/oidc (PKCE login, callback server, logout).
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "oidc"))

from test_pkce import (  # noqa: E402
    ISSUER,
    CallbackHandler,
    get_json,
    authorize,
    exchange_code,
    check_access_token,
    require,
)
from test_api_security import logout  # noqa: E402


GATEWAY = "http://localhost:6064"
DELIVERY_SERVICE = "http://localhost:6065"
EUREKA = "http://localhost:8761"

ENDPOINT = "/api/deliveries/discovery/test"

EXPECTED_BODY = {"service": "delivery-service", "status": "OK"}

ERRORS = {
    401: {
        "status": 401,
        "error": "UNAUTHORIZED",
        "message": "Authentication required or invalid token",
    },
    403: {
        "status": 403,
        "error": "FORBIDDEN",
        "message": "Access denied",
    },
}

ROUTE_TIMEOUT_SECONDS = 90

EXPECTED_CHECKS = 12


# ==================================================
# HTTP CLIENT
# ==================================================

def request(url, token=None, accept=None):

    headers = {}

    if token is not None:
        headers["Authorization"] = "Bearer " + token

    if accept is not None:
        headers["Accept"] = accept

    try:
        with urlopen(Request(url, headers=headers), timeout=15) as response:
            return response.status, response.headers, response.read()

    except HTTPError as error:
        return error.code, error.headers, error.read()


def check(label, url, token, expected_status, expected_body=None):

    status, headers, raw = request(url, token)

    require(
        status == expected_status,
        f"{label}: expected HTTP {expected_status}, got {status}",
    )

    if expected_status in ERRORS:
        expected_body = ERRORS[expected_status]

    if expected_body is not None:

        content_type = headers.get("Content-Type", "")

        require(
            content_type.split(";")[0].strip().lower()
            == "application/json",
            f"{label}: unexpected Content-Type {content_type}",
        )

        require(
            json.loads(raw) == expected_body,
            f"{label}: unexpected response body",
        )

    if expected_status == 401:

        challenge = headers.get("WWW-Authenticate", "")

        require(
            challenge.startswith("Bearer"),
            f"{label}: missing Bearer challenge",
        )

        require(
            ("invalid_token" in challenge) == (token is not None),
            f"{label}: unexpected invalid_token challenge",
        )

    print(f"[PASS] {label:48} | HTTP {status}")


# ==================================================
# INFRASTRUCTURE
# ==================================================

def eureka_instances(application):

    status, _, raw = request(
        f"{EUREKA}/eureka/apps/{application}",
        accept="application/json",
    )

    require(status == 200, f"{application} is not registered in Eureka")

    instances = json.loads(raw)["application"]["instance"]

    # Eureka returns an object for a single instance in some formats.
    return instances if isinstance(instances, list) else [instances]


def test_infrastructure():

    print("\n=== INFRASTRUCTURE ===\n")

    # The health indicator includes the Oracle DataSource.
    status, _, raw = request(DELIVERY_SERVICE + "/actuator/health")

    require(
        status == 200 and json.loads(raw).get("status") == "UP",
        "Delivery Service is not healthy",
    )

    print(f"[PASS] {'Delivery Service health (Oracle included)':48} | HTTP {status}")

    for instance in eureka_instances("DELIVERY-SERVICE"):

        metadata = instance.get("metadata", {})

        require(instance["status"] == "UP", "Delivery Service is not UP")

        require(
            metadata.get("gateway-public") == "true"
            and metadata.get("gateway-path") == "/api/deliveries/**",
            "Unexpected Delivery Service routing metadata",
        )

    print(f"[PASS] {'Eureka registration and routing metadata':48} | UP")

    for instance in eureka_instances("LOGIFLOW-API"):

        patterns = [
            pattern.strip()
            for pattern in instance.get("metadata", {})
            .get("gateway-path", "")
            .split(",")
        ]

        require(
            "/api/**" not in patterns
            and not any(p.startswith("/api/deliveries") for p in patterns),
            "Backend API route overlaps /api/deliveries/**",
        )

    print(f"[PASS] {'No route conflict with Backend API':48} | OK")

    return 3


# ==================================================
# UNAUTHENTICATED REQUESTS
# ==================================================

def test_unauthenticated_requests():

    print("\n=== MISSING AND INVALID TOKENS ===\n")

    for name, base in (("Gateway", GATEWAY), ("Service", DELIVERY_SERVICE)):
        check(f"{name} | no token", base + ENDPOINT, None, 401)
        check(f"{name} | invalid token", base + ENDPOINT, "invalid-token", 401)

    return 4


# ==================================================
# AUTHENTICATED REQUESTS
# ==================================================

def login(server, metadata, username):

    print(f"\nPlease authenticate as: {username}")

    code, verifier, _ = authorize(server, metadata, username)

    status, tokens = exchange_code(metadata, code, verifier)

    require(status == 200, "Token exchange failed")

    check_access_token(tokens["access_token"], username)

    return tokens


def wait_for_route(token):

    # The Gateway refreshes its Eureka registry periodically.
    deadline = time.monotonic() + ROUTE_TIMEOUT_SECONDS

    while request(GATEWAY + ENDPOINT, token)[0] == 404:

        require(
            time.monotonic() < deadline,
            "Gateway route to delivery-service not available",
        )

        time.sleep(5)


def test_client(server, metadata):

    tokens = login(server, metadata, "client1")
    token = tokens["access_token"]

    print("\n=== client1 (CLIENT) ===\n")

    wait_for_route(token)

    check("Gateway | dynamic route, original path", GATEWAY + ENDPOINT,
          token, 200, EXPECTED_BODY)
    check("Service | direct access", DELIVERY_SERVICE + ENDPOINT,
          token, 200, EXPECTED_BODY)
    check("Gateway | internal Actuator not routed", GATEWAY + "/actuator/info",
          token, 404)

    logout(server, metadata, tokens, "client1")

    return 3


def test_driver(server, metadata):

    tokens = login(server, metadata, "driver1")
    token = tokens["access_token"]

    print("\n=== driver1 (DRIVER) ===\n")

    check("Gateway | unauthorized role", GATEWAY + ENDPOINT, token, 403)
    check("Service | unauthorized role", DELIVERY_SERVICE + ENDPOINT,
          token, 403)

    logout(server, metadata, tokens, "driver1")

    return 2


# ==================================================
# MAIN
# ==================================================

def run():

    passed = test_infrastructure()
    passed += test_unauthenticated_requests()

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")

    require(metadata["issuer"] == ISSUER, "OIDC discovery mismatch")

    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:
        passed += test_client(server, metadata)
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

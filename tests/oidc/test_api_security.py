import json
import secrets

from http.server import HTTPServer
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from urllib.parse import urlencode

from test_pkce import (
    ISSUER,
    LOGOUT_URI,
    USERS,
    CallbackHandler,
    get_json,
    authorize,
    exchange_code,
    check_access_token,
    wait_callback,
    require,
)


SERVICES = {
    "Backend": "http://localhost:6060",
    "Gateway": "http://localhost:6064",
}

ENDPOINTS = {
    "/api/me": None,
    "/api/client/test": "CLIENT",
    "/api/driver/test": "DRIVER",
    "/api/admin/test": "ADMIN",
}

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

EXPECTED_CHECKS = 46


# ==================================================
# HTTP CLIENT
# ==================================================

def request(url, token=None):

    headers = {}

    if token is not None:
        headers["Authorization"] = "Bearer " + token

    req = Request(url, headers=headers)

    try:
        with urlopen(req, timeout=15) as response:
            return (
                response.status,
                response.headers,
                response.read(),
            )

    except HTTPError as error:
        return (
            error.code,
            error.headers,
            error.read(),
        )


# ==================================================
# RESPONSE VALIDATION
# ==================================================

def verify_response(
        service,
        endpoint,
        token,
        expected_status,
        label,
):

    status, headers, raw = request(
        SERVICES[service] + endpoint,
        token,
        )

    require(
        status == expected_status,
        f"{service} {endpoint}: "
        f"expected {expected_status}, got {status}",
        )

    content_type = headers.get("Content-Type", "")

    require(
        content_type.split(";")[0].strip().lower()
        == "application/json",
        f"Unexpected Content-Type: {content_type}",
        )

    body = json.loads(raw)

    if expected_status in ERRORS:

        require(
            body == ERRORS[expected_status],
            f"Unexpected security error for {endpoint}",
            )

    if expected_status == 401:

        challenge = headers.get("WWW-Authenticate", "")

        require(
            challenge.startswith("Bearer"),
            "Missing Bearer authentication challenge",
        )

        if token is not None:

            require(
                "invalid_token" in challenge,
                "Missing invalid_token error",
                )

        else:

            require(
                "invalid_token" not in challenge,
                "Missing token must not produce invalid_token",
                )

    print(
        f"[PASS] {service:7} | {label:13} | "
        f"{endpoint:20} | HTTP {status}"
    )

    return body


# ==================================================
# UNAUTHENTICATED REQUESTS
# ==================================================

def test_unauthenticated_requests():

    passed = 0

    print("\n=== MISSING AND INVALID TOKENS ===\n")

    for service in SERVICES:

        for endpoint in ENDPOINTS:

            verify_response(
                service,
                endpoint,
                None,
                401,
                "No token",
            )

            verify_response(
                service,
                endpoint,
                "invalid-token",
                401,
                "Invalid token",
            )

            passed += 2

    return passed


# ==================================================
# KEYCLOAK SESSION MANAGEMENT
# ==================================================

def logout(server, metadata, tokens, username):

    logout_state = secrets.token_urlsafe(32)

    logout_params = {
        "id_token_hint": tokens["id_token"],
        "post_logout_redirect_uri": LOGOUT_URI,
        "state": logout_state,
    }

    wait_callback(
        server,
        metadata["end_session_endpoint"]
        + "?" + urlencode(logout_params),
        "/",
        logout_state,
        )

    print(f"[PASS] {username} logged out")


# ==================================================
# AUTHENTICATED REQUESTS
# ==================================================

def test_authenticated_requests(
        server,
        metadata,
        username,
        role,
):

    passed = 0

    print(f"\n=== TESTING {username} ({role}) ===\n")
    print(f"Please authenticate as: {username}")

    code, verifier, _ = authorize(
        server,
        metadata,
        username,
        force_login=True,
    )

    status, tokens = exchange_code(
        metadata,
        code,
        verifier,
    )

    require(status == 200, "Token exchange failed")

    access_token = tokens["access_token"]
    id_token = tokens["id_token"]

    claims = check_access_token(
        access_token,
        username,
    )

    audience = claims.get("aud", [])

    if isinstance(audience, str):
        audience = [audience]

    require(
        "logiflow-api" in audience,
        "Invalid API audience",
        )

    for service in SERVICES:

        # ID tokens must not authorize API requests.

        verify_response(
            service,
            "/api/me",
            id_token,
            401,
            "ID token",
        )

        passed += 1

        # Verify role-based authorization.

        for endpoint, required_role in ENDPOINTS.items():

            expected_status = (
                200
                if required_role is None or required_role == role
                else 403
            )

            body = verify_response(
                service,
                endpoint,
                access_token,
                expected_status,
                role,
            )

            if endpoint == "/api/me":

                require(
                    body["username"] == username,
                    "Unexpected username",
                    )

                require(
                    body["subject"] == claims["sub"],
                    "Unexpected subject",
                    )

                require(
                    body["roles"] == [role],
                    "Unexpected business roles",
                    )

            passed += 1

    logout(
        server,
        metadata,
        tokens,
        username,
    )

    return passed


# ==================================================
# TEST RUNNER
# ==================================================

def run():

    passed = test_unauthenticated_requests()

    metadata = get_json(
        ISSUER + "/.well-known/openid-configuration"
    )

    require(
        metadata["issuer"] == ISSUER,
        "OIDC discovery mismatch",
        )

    with HTTPServer(
            ("127.0.0.1", 6062),
            CallbackHandler,
    ) as server:

        for username, role in USERS.items():

            passed += test_authenticated_requests(
                server,
                metadata,
                username,
                role,
            )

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

    except (RuntimeError, OSError, ValueError) as error:
        raise SystemExit(f"[FAIL] {error}")
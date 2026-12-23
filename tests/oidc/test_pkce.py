import argparse
import base64
import hashlib
import json
import secrets
import time
import webbrowser

from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.error import HTTPError
from urllib.parse import urlencode, urlparse, parse_qs
from urllib.request import urlopen, Request


ISSUER = "http://localhost:6061/realms/smartdelivery"
CLIENT_ID = "flutter-web"
REDIRECT_URI = "http://localhost:6062/auth/callback"
LOGOUT_URI = "http://localhost:6062/"

USERS = {
    "client1": "CLIENT",
    "driver1": "DRIVER",
    "admin1": "ADMIN",
}


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def base64url(data):
    return base64.urlsafe_b64encode(data).decode().rstrip("=")


def decode_jwt(token):
    payload = token.split(".")[1]
    payload += "=" * (-len(payload) % 4)
    return json.loads(base64.urlsafe_b64decode(payload))


def get_json(url):
    with urlopen(url, timeout=15) as response:
        return json.load(response)


def post_form(url, data):
    request = Request(
        url,
        data=urlencode(data).encode(),
        headers={
            "Content-Type": "application/x-www-form-urlencoded"
        },
        method="POST",
    )

    try:
        with urlopen(request, timeout=15) as response:
            return response.status, json.load(response)

    except HTTPError as error:
        return error.code, json.load(error)


class CallbackHandler(BaseHTTPRequestHandler):

    def log_message(self, *args):
        # Never log authorization codes or tokens.
        pass

    def do_GET(self):
        parsed = urlparse(self.path)
        params = parse_qs(parsed.query)

        if (
                parsed.path != self.server.expected_path
                or params.get("state") != [self.server.expected_state]
        ):
            self.send_error(400)
            return

        self.server.callback = params

        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.end_headers()
        self.wfile.write(
            b"Callback received. Return to the terminal."
        )


def wait_callback(server, url, path, state):
    server.callback = None
    server.expected_path = path
    server.expected_state = state
    server.timeout = 1

    webbrowser.open(url)

    deadline = time.monotonic() + 300

    while server.callback is None:
        require(
            time.monotonic() < deadline,
            "Callback timeout",
            )
        server.handle_request()

    require(
        "error" not in server.callback,
        "OIDC authorization or logout failed",
        )

    return server.callback


def authorize(server, metadata, username, force_login=True):
    verifier = secrets.token_urlsafe(48)

    challenge = base64url(
        hashlib.sha256(verifier.encode()).digest()
    )

    state = secrets.token_urlsafe(32)
    nonce = secrets.token_urlsafe(32)

    params = {
        "client_id": CLIENT_ID,
        "redirect_uri": REDIRECT_URI,
        "response_type": "code",
        "scope": "openid profile email",
        "code_challenge": challenge,
        "code_challenge_method": "S256",
        "state": state,
        "nonce": nonce,
        "login_hint": username,
    }

    if force_login:
        params["prompt"] = "login"

    callback = wait_callback(
        server,
        metadata["authorization_endpoint"]
        + "?" + urlencode(params),
        "/auth/callback",
        state,
        )

    return callback["code"][0], verifier, nonce


def exchange_code(metadata, code, verifier):
    return post_form(
        metadata["token_endpoint"],
        {
            "grant_type": "authorization_code",
            "client_id": CLIENT_ID,
            "redirect_uri": REDIRECT_URI,
            "code": code,
            "code_verifier": verifier,
        },
    )


def refresh(metadata, refresh_token):
    return post_form(
        metadata["token_endpoint"],
        {
            "grant_type": "refresh_token",
            "client_id": CLIENT_ID,
            "refresh_token": refresh_token,
        },
    )


def check_access_token(token, username):
    claims = decode_jwt(token)

    roles = set(
        claims.get("realm_access", {}).get("roles", [])
    )

    business_roles = roles.intersection(USERS.values())

    require(claims["iss"] == ISSUER, "Invalid issuer")
    require(claims["azp"] == CLIENT_ID, "Invalid client")
    require(claims["exp"] > time.time(), "Expired token")
    require(bool(claims["sub"]), "Missing subject")

    require(
        claims["preferred_username"] == username,
        "Unexpected username",
        )

    require(
        business_roles == {USERS[username]},
        "Unexpected business roles",
        )

    return claims


def run(username, negative_test):
    metadata = get_json(
        ISSUER + "/.well-known/openid-configuration"
    )

    require(metadata["issuer"] == ISSUER, "Discovery mismatch")

    print(f"Testing user: {username}")
    print("[PASS] OIDC discovery")

    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:

        if negative_test:
            code, verifier, _ = authorize(
                server, metadata, username
            )

            wrong_verifier = secrets.token_urlsafe(48)

            status, response = exchange_code(
                metadata, code, wrong_verifier
            )

            require(
                status == 400
                and response.get("error") == "invalid_grant",
                "Invalid verifier was not rejected as expected",
                )

            print("[PASS] Invalid PKCE verifier rejected")

        code, verifier, nonce = authorize(
            server,
            metadata,
            username,
            force_login=not negative_test,
        )

        status, tokens = exchange_code(
            metadata, code, verifier
        )

        require(status == 200, "Token exchange failed")

        print("[PASS] Authorization Code + PKCE")

        claims = check_access_token(
            tokens["access_token"], username
        )

        id_claims = decode_jwt(tokens["id_token"])

        require(id_claims["iss"] == ISSUER, "Invalid ID issuer")
        require(id_claims["nonce"] == nonce, "Invalid nonce")
        require(id_claims["sub"] == claims["sub"], "Subject mismatch")
        require(id_claims["exp"] > time.time(), "Expired ID token")

        audience = id_claims.get("aud", [])

        if isinstance(audience, str):
            audience = [audience]

        require(CLIENT_ID in audience, "Invalid ID audience")

        print("[PASS] JWT claims")
        print("       Username:", username)
        print("       Role:", USERS[username])
        print("       Issuer:", claims["iss"])
        print("       Client:", claims["azp"])
        print("       Access audience:", claims.get("aud"))
        print("       Remaining seconds:", int(claims["exp"] - time.time()))

        status, refreshed = refresh(
            metadata, tokens["refresh_token"]
        )

        require(status == 200, "Refresh failed")

        check_access_token(
            refreshed["access_token"], username
        )

        print("[PASS] Refresh token")

        refresh_token = refreshed.get(
            "refresh_token", tokens["refresh_token"]
        )

        logout_state = secrets.token_urlsafe(32)

        logout_params = {
            "id_token_hint": refreshed.get(
                "id_token", tokens["id_token"]
            ),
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

        print("[PASS] Logout callback")

        status, response = refresh(
            metadata, refresh_token
        )

        require(
            status == 400
            and response.get("error") == "invalid_grant",
            "Refresh token was not rejected after logout",
            )

        print("[PASS] Refresh rejected after logout")

    print(f"\nALL TESTS PASSED: {username}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()

    parser.add_argument(
        "username",
        choices=USERS.keys(),
    )

    parser.add_argument(
        "--negative",
        action="store_true",
        help="Test rejection of an invalid PKCE verifier",
    )

    args = parser.parse_args()

    try:
        run(args.username, args.negative)
    except RuntimeError as error:
        raise SystemExit(f"[FAIL] {error}")

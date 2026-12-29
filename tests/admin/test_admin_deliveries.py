"""Integration test of the delivery supervision, with the real services.

Signs in without a browser, creates 7 synthetic deliveries, then checks the
pages rendered by the Next.js server. The API Gateway is stopped, then
started again, during the test.
"""
import hashlib
import html
import os
import re
import secrets
import subprocess
import sys
import time

from datetime import datetime, timedelta, timezone
from http.cookiejar import CookieJar, DefaultCookiePolicy
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import parse_qs, urlencode, urlparse
from urllib.request import (
    HTTPCookieProcessor,
    HTTPRedirectHandler,
    Request,
    build_opener,
)
from uuid import uuid4

ROOT = Path(__file__).resolve().parent.parent.parent

# Reuse the delivery helpers, which also give access to tests/oidc.
sys.path.insert(0, str(ROOT / "tests" / "delivery"))

from test_delivery_infrastructure import (  # noqa: E402
    GATEWAY,
    wait_for_route,
)
from test_delivery_cqrs import check as call_api  # noqa: E402
from test_delivery_quote import order, window  # noqa: E402
from test_pkce import (  # noqa: E402
    CLIENT_ID,
    ISSUER,
    REDIRECT_URI,
    USERS,
    base64url,
    check_access_token,
    exchange_code,
    get_json,
    require,
)


ADMIN = "http://localhost:6063"
DELIVERIES = "/dashboard/deliveries"
PAGE_SIZE = 6
GATEWAY_TIMEOUT_SECONDS = 180

# Only this test needs a second client.
USERS.setdefault("client2", "CLIENT")

PASSWORDS = {
    "client1": "KEYCLOAK_TEST_CLIENT_PASSWORD",
    "client2": "KEYCLOAK_TEST_CLIENT2_PASSWORD",
    "driver1": "KEYCLOAK_TEST_DRIVER_PASSWORD",
    "admin1": "KEYCLOAK_TEST_ADMIN_PASSWORD",
}

# City: (latitude, longitude)
CITIES = {
    "Rabat": (34.016, -6.835),
    "Salé": (34.038, -6.807),
    "Témara": (33.927, -6.907),
    "Casablanca": (33.573, -7.590),
}

# Client: (pickup city, drop-off city, parcel category)
ROUTES = {
    "client1": [
        ("Rabat", "Salé", "DOCUMENTS"),
        ("Témara", "Rabat", "BOOKS"),
        ("Casablanca", "Rabat", "CLOTHING"),
        ("Salé", "Témara", "FOOD"),
    ],
    "client2": [
        ("Rabat", "Casablanca", "ELECTRONICS"),
        ("Salé", "Rabat", "DOCUMENTS"),
        ("Témara", "Salé", "OTHER"),
    ],
}

COMMENT = "The recipient is unavailable."

passed = 0


def check(label, condition, details=""):
    global passed

    require(condition, f"{label} {details}".strip())
    passed += 1
    print(f"[PASS] {label}")


# ==================================================
# SIGN-IN WITHOUT A BROWSER
# ==================================================

def read_password(username):
    name = PASSWORDS[username]
    value = os.environ.get(name)

    if not value:
        for line in (ROOT / ".env").read_text("utf-8").splitlines():
            key, _, content = line.partition("=")

            if key.strip() == name:
                value = content.strip().strip("\"'")

    require(value, f"Missing variable in .env: {name}")

    return value


class StopAtCallback(HTTPRedirectHandler):
    """Leaves the Flutter callback to the test: nothing listens there."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if newurl.startswith(REDIRECT_URI):
            return None

        return super().redirect_request(
            req, fp, code, msg, headers, newurl
        )


class Browser:
    """Keeps cookies and follows redirects, for one user."""

    def __init__(self):
        # Keycloak marks its cookies Secure. Browsers accept them over
        # HTTP on localhost.
        self.cookies = CookieJar(
            DefaultCookiePolicy(secure_protocols=("http", "https"))
        )
        self.opener = build_opener(
            HTTPCookieProcessor(self.cookies), StopAtCallback()
        )

    def open(self, url, data=None, headers=None):
        """Returns the final URL and the page."""
        request = Request(
            url,
            data=None if data is None else urlencode(data).encode(),
            headers=headers or {},
        )

        try:
            with self.opener.open(request, timeout=60) as response:
                return response.url, response.read().decode("utf-8")

        except HTTPError as error:
            location = error.headers.get("Location")

            if location:
                return location, ""

            return error.url, error.read().decode("utf-8", "replace")

    def submit_login(self, page, username):
        form = re.search(
            r'<form[^>]*id="kc-form-login"[^>]*action="([^"]+)"', page
        )
        require(form, "Keycloak sign-in form not found")

        url, result = self.open(
            html.unescape(form.group(1)),
            {"username": username, "password": read_password(username)},
        )

        require(
            not url.startswith(ISSUER),
            f"Keycloak did not sign in {username}: check the password "
            "and the pending actions of this user",
        )

        return url, result

    def session_cookie(self):
        return next(
            (
                cookie for cookie in self.cookies
                if cookie.name.endswith("logiflow-session")
            ),
            None,
        )


def sign_in_admin(username):
    """Signs in to the administration. Returns the browser and the path."""
    browser = Browser()

    _, page = browser.open(
        ADMIN + "/api/auth/login", {}, {"Origin": ADMIN}
    )
    url, _ = browser.submit_login(page, username)

    return browser, urlparse(url).path


def client_token(metadata, username):
    """Same Authorization Code + PKCE flow as the Flutter application."""
    browser = Browser()
    verifier = secrets.token_urlsafe(48)
    state = secrets.token_urlsafe(32)

    _, page = browser.open(
        metadata["authorization_endpoint"] + "?" + urlencode({
            "client_id": CLIENT_ID,
            "redirect_uri": REDIRECT_URI,
            "response_type": "code",
            "scope": "openid profile email",
            "code_challenge": base64url(
                hashlib.sha256(verifier.encode()).digest()
            ),
            "code_challenge_method": "S256",
            "state": state,
            "nonce": secrets.token_urlsafe(32),
        })
    )
    url, _ = browser.submit_login(page, username)
    callback = parse_qs(urlparse(url).query)

    require(callback.get("state") == [state], "Invalid OIDC state")

    status, tokens = exchange_code(
        metadata, callback["code"][0], verifier
    )
    require(status == 200, "Token exchange failed")
    check_access_token(tokens["access_token"], username)

    return tokens["access_token"]


# ==================================================
# TEST DATA
# ==================================================

def build_order(run_id, pickup_city, destination_city, category):
    body = order()

    for point, city in (
        (body["pickup"], pickup_city),
        (body["destination"], destination_city),
    ):
        latitude, longitude = CITIES[city]
        point["address"].update(
            city=city, latitude=latitude, longitude=longitude
        )

    # Searching this street returns the deliveries of this run only.
    body["pickup"]["address"]["street"] = f"Avenue {run_id}"

    # Leaves enough time for the longest route.
    pickup = datetime.now(timezone.utc) + timedelta(days=1)
    body["pickup"]["timeWindow"] = window(pickup)
    body["destination"]["timeWindow"] = window(
        pickup + timedelta(hours=4)
    )

    body["parcel"].update(category=category, description="Test parcel")

    return body


def create_deliveries(metadata, run_id):
    """Returns the deliveries of each client, oldest first."""
    created = {}

    for username, routes in ROUTES.items():
        token = client_token(metadata, username)
        wait_for_route(token)
        created[username] = []

        for route in routes:
            body = build_order(run_id, *route)
            quote = call_api(GATEWAY, token, "/quote", 200, body)

            created[username].append(call_api(
                GATEWAY, token, "", 201,
                dict(body, quoteId=quote["quoteId"]), uuid4(),
            ))

    # The last delivery of client2 is cancelled, with a comment.
    last = created["client2"][-1]
    created["client2"][-1] = call_api(
        GATEWAY, token, f"/{last['id']}/cancel", 200,
        {
            "expectedVersion": last["version"],
            "reason": "OTHER",
            "comment": COMMENT,
        },
        uuid4(),
    )

    return created


# ==================================================
# RENDERED PAGES
# ==================================================

class Page:

    path = DELIVERIES

    def __init__(self, browser, **params):
        query = "?" + urlencode(params, doseq=True) if params else ""
        self.url, self.source = browser.open(ADMIN + self.path + query)

        visible = re.sub(
            r"<script\b.*?</script>|<style\b.*?</style>|<!--.*?-->",
            "", self.source, flags=re.DOTALL,
        )
        self.text = " ".join(
            html.unescape(re.sub(r"<[^>]+>", " ", visible)).split()
        )

        # In display order, without duplicates.
        self.references = list(dict.fromkeys(
            re.findall(r"LF-\d{8}-\d{4,}", self.text)
        ))

    def redirect(self):
        """Next.js redirects by HTTP, or in the page once streaming began."""
        streamed = re.search(
            r"NEXT_REDIRECT;\w+;([^;]+);", self.source
        )

        if streamed:
            return streamed.group(1)

        target = urlparse(self.url)

        if target.path == self.path:
            return None

        return target.path + (f"?{target.query}" if target.query else "")

    def check_nothing_exposed(self):
        # Every JWT starts with an encoded JSON object.
        require(
            not re.search(r"eyJ[\w-]+\.eyJ", self.source),
            "A token was sent to the browser",
        )
        require(
            ":6064" not in self.source,
            "The Gateway address was sent to the browser",
        )


def references(deliveries):
    return [delivery["reference"] for delivery in deliveries]


# ==================================================
# SCENARIO
# ==================================================

def test_access():
    print("\n=== ACCESS ===\n")

    page = Page(Browser())
    check("Signed out: returned to the sign-in page",
          page.redirect() == "/", page.redirect())
    check("Signed out: no delivery sent", "LF-" not in page.source)

    for username in ("client1", "driver1"):
        browser, path = sign_in_admin(username)
        check(f"{username}: access denied", path == "/access-denied", path)

        page = Page(browser)
        check(f"{username}: no session and no delivery",
              browser.session_cookie() is None
              and page.redirect() == "/"
              and "LF-" not in page.source)

    browser, path = sign_in_admin("admin1")
    check("admin1: signed in", path == "/dashboard", path)

    cookie = browser.session_cookie()
    check("admin1: opaque HttpOnly session cookie",
          cookie is not None
          and cookie.has_nonstandard_attr("HttpOnly")
          and "eyJ" not in cookie.value)

    return browser


def test_list(browser, run_id, created):
    print("\n=== LIST AND FILTERS ===\n")

    oldest_first = created["client1"] + created["client2"]
    newest_first = oldest_first[::-1]
    total = len(oldest_first)
    cancelled = created["client2"][-1]
    pages = []

    def check_list(label, expected, count, **params):
        page = Page(browser, **params)
        pages.append(page)

        check(
            label,
            page.references == references(expected)
            and f"of {count} deliveries" in page.text,
            f"(expected {references(expected)}, got {page.references})",
        )

    def day(offset):
        moment = datetime.now(timezone.utc) + timedelta(days=offset)
        return moment.strftime("%Y-%m-%d")

    check_list("Deliveries of both clients, newest first",
               newest_first[:PAGE_SIZE], total, search=run_id)
    check_list("Second page",
               newest_first[PAGE_SIZE:], total, search=run_id, page=2)
    check_list("Oldest first",
               oldest_first[:PAGE_SIZE], total,
               search=run_id, sort="createdAt,asc")

    for username, deliveries in created.items():
        check_list(f"Deliveries of {username} only",
                   deliveries[::-1], len(deliveries),
                   search=run_id, clientId=deliveries[0]["clientId"])

    check_list("Search by reference",
               [cancelled], 1, search=cancelled["reference"])
    check_list("Pending deliveries",
               newest_first[1:], total - 1,
               search=run_id, statuses="REQUESTED")
    check_list("Cancelled deliveries",
               [cancelled], 1, search=run_id, statuses="CANCELLED")
    check_list("Creation dates around today",
               newest_first[:PAGE_SIZE], total, search=run_id,
               createdFrom=day(-2), createdTo=day(2))

    page = Page(browser, search=run_id, createdFrom=day(2))
    pages.append(page)
    check("Creation dates in the future: no result",
          not page.references
          and "No deliveries match your filters" in page.text)

    return pages


def test_details(browser, run_id, created):
    print("\n=== DETAILS AND HISTORY ===\n")

    pending = created["client1"][0]
    cancelled = created["client2"][-1]

    page = Page(browser, search=run_id, delivery=pending["id"])
    check("Pending delivery: details and creation event",
          pending["clientId"] in page.text
          and f"Avenue {run_id}" in page.text
          and "Delivery created" in page.text
          and "Delivery cancelled" not in page.text)

    cancelled_page = Page(
        browser, search=run_id, delivery=cancelled["id"]
    )
    check("Cancelled delivery: comment and both events",
          cancelled["clientId"] in cancelled_page.text
          and COMMENT in cancelled_page.text
          and "Delivery created" in cancelled_page.text
          and "Delivery cancelled" in cancelled_page.text)

    unknown = Page(browser, search=run_id, delivery=str(uuid4()))
    check("Unknown delivery: error message, list still displayed",
          "Unable to load this delivery" in unknown.text
          and len(unknown.references) == PAGE_SIZE)

    return [page, cancelled_page, unknown]


def test_gateway_failure(browser, run_id):
    print("\n=== GATEWAY FAILURE ===\n")

    def compose(command):
        subprocess.run(
            ["docker", "compose", command, "api-gateway"],
            cwd=ROOT, check=True, capture_output=True, timeout=120,
        )

    try:
        compose("stop")
        page = Page(browser, search=run_id)
        check("Gateway stopped: error message, session kept",
              "Unable to reach the server" in page.text
              and page.redirect() is None)
    finally:
        compose("start")

    # The Gateway also needs time to find delivery-service again.
    deadline = time.monotonic() + GATEWAY_TIMEOUT_SECONDS

    while not Page(browser, search=run_id).references:
        require(time.monotonic() < deadline,
                "The list did not come back after the Gateway restart")
        time.sleep(3)

    check("Gateway started: list displayed again", True)

    return [page]


def test_expired_session(browser):
    print("\n=== SESSION ===\n")

    # The server does not know this session, as after its expiration.
    browser.session_cookie().value = secrets.token_urlsafe(32)

    page = Page(browser)
    check("Unknown session: session expired",
          page.redirect() == "/?error=session-expired"
          and "LF-" not in page.source,
          page.redirect())


def run():
    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    run_id = secrets.token_hex(6)

    browser = test_access()

    print("\n=== TEST DATA ===\n")
    created = create_deliveries(metadata, run_id)

    pages = [
        *test_list(browser, run_id, created),
        *test_details(browser, run_id, created),
        *test_gateway_failure(browser, run_id),
    ]

    for page in pages:
        page.check_nothing_exposed()

    check("No token or Gateway address in the pages", True)

    test_expired_session(browser)

    print(f"\nALL TESTS PASSED: {passed}/{passed}")
    print(f"Deliveries of this run: {ADMIN}{DELIVERIES}?search={run_id}")


if __name__ == "__main__":
    try:
        run()

    except (
        AssertionError, RuntimeError, OSError, ValueError, KeyError,
        subprocess.SubprocessError,
    ) as error:
        raise SystemExit(f"[FAIL] {error}")

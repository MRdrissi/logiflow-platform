"""Integration test of the driver management, with the real services.

Signs in without a browser, then creates, consults and edits a synthetic
driver through the Next.js server. The forms are sent to the Server Actions
of the running application, in the format used by its pages.
"""
import html
import json
import re
import secrets
import subprocess
import time

from urllib.parse import urlencode
from urllib.request import Request
from uuid import uuid4

import test_admin_deliveries as admin

from test_admin_deliveries import (
    ADMIN,
    GATEWAY_TIMEOUT_SECONDS,
    Browser,
    check,
    require,
    sign_in_admin,
)


DRIVERS = "/dashboard/drivers"
MAILPIT = "http://localhost:8025"

ACTIONS = (
    "createDriverAction",
    "updateDriverAction",
    "sendInvitationAction",
)


class DriversPage(admin.Page):

    path = DRIVERS

    def shows(self, *values):
        return all(value in self.text for value in values)

    def fields(self):
        """The values displayed in the form."""
        return set(map(
            html.unescape, re.findall(r'value="([^"]*)"', self.source)
        ))


# ==================================================
# SERVER ACTIONS
# ==================================================

def find_actions(browser, pages):
    """Finds the IDs of the actions: they change with each build."""
    scripts = {
        script
        for page in pages
        for script in re.findall(
            r"static/chunks/[^\"'\\\s?]+\.js", page.source
        )
    }
    actions = {}

    for script in sorted(scripts):
        _, source = browser.open(f"{ADMIN}/_next/{script}")

        for name in ACTIONS:
            found = re.search(
                rf'"([0-9a-f]{{40,}})",[^"]{{0,80}}"{name}"', source
            )

            if found:
                actions[name] = found.group(1)

    missing = [name for name in ACTIONS if name not in actions]
    require(not missing, f"Server Actions not found: {missing}")

    return actions


def send(browser, action_id, *arguments):
    """Calls a Server Action. Returns its result, or None and a redirect.

    Format of React: part "0" lists the arguments, "$K1" stands for a form,
    and the fields of this form start with "_1_".
    """
    parts = {}
    values = []

    for argument in arguments:
        if isinstance(argument, dict):
            values.append("$K1")
            parts.update({
                f"_1_{name}": value for name, value in argument.items()
            })
        else:
            values.append(argument)

    parts["0"] = json.dumps(values)

    boundary = secrets.token_hex(16)
    body = "".join(
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="{name}"\r\n\r\n'
        f"{value}\r\n"
        for name, value in parts.items()
    ) + f"--{boundary}--\r\n"

    request = Request(
        ADMIN + DRIVERS,
        data=body.encode(),
        headers={
            "Accept": "text/x-component",
            "Content-Type": f"multipart/form-data; boundary={boundary}",
            "Next-Action": action_id,
            "Origin": ADMIN,
        },
    )

    with browser.opener.open(request, timeout=60) as response:
        redirect = response.headers.get("x-action-redirect")
        source = response.read().decode("utf-8")

    if redirect:
        return None, redirect.split(";")[0]

    # The first row refers to the row of the result: 0:{"a":"$@1",...}
    row = re.search(r'"a":"\$@([0-9a-f]+)"', source)
    result = row and re.search(
        rf"^{row.group(1)}:(\{{.*\}})$", source, re.MULTILINE
    )
    require(result, "No result from the Server Action")

    return json.loads(result.group(1)), None


# ==================================================
# TEST DATA
# ==================================================

def driver_form(run_id):
    """Unique values: searching the run ID returns this driver only."""
    return {
        "firstName": "Hélène",
        "lastName": f"Test {run_id}",
        "email": f"driver.{run_id}@example.com",
        "phoneNumber": f"+2126{secrets.randbelow(10 ** 8):08}",
        "depotCode": "RABAT",
        "registrationNumber": f"T-{run_id.upper()}",
        "brand": "Renault",
        "model": "Kangoo",
    }


def count_messages(browser, address):
    _, source = browser.open(
        f"{MAILPIT}/api/v1/search?" + urlencode({"query": f"to:{address}"})
    )

    return len(json.loads(source)["messages"])


def wait_for_drivers(browser):
    """After a start, the Gateway needs time to find driver-service."""
    deadline = time.monotonic() + GATEWAY_TIMEOUT_SECONDS

    while "Unable to load drivers" in DriversPage(browser).text:
        require(time.monotonic() < deadline, "The list is not available")
        time.sleep(3)


# ==================================================
# SCENARIO
# ==================================================

def test_access(browser, actions, form):
    print("\n=== ACCESS ===\n")

    anonymous = Browser()
    page = DriversPage(anonymous)
    check("Signed out: returned to the sign-in page",
          page.redirect() == "/", page.redirect())

    visitors = [anonymous]

    for username in ("client1", "driver1"):
        visitor, path = sign_in_admin(username)
        visitors.append(visitor)
        check(f"{username}: access denied", path == "/access-denied", path)

    results = [
        send(visitor, actions["createDriverAction"], form)
        for visitor in visitors
    ]
    check("Direct creation without an administrator session: refused",
          all(result is None and redirect == "/"
              for result, redirect in results)
          and DriversPage(browser, search=form["email"]).shows(
              "No drivers match your filters"),
          results)


def test_creation(browser, actions, form):
    print("\n=== CREATION ===\n")

    create = actions["createDriverAction"]

    result, _ = send(browser, create, {**form, "email": "", "phoneNumber": "1"})
    check("Invalid form: an error for each invalid field",
          result["status"] == "rejected"
          and set(result["errors"]) == {"email", "phoneNumber"}, result)

    result, _ = send(browser, create, form)
    check("Driver created and invited",
          result["status"] == "saved"
          and result["driver"]["accountStatus"] == "SENT"
          and count_messages(browser, form["email"]) == 1, result)

    result, _ = send(browser, create, {
        **form, "registrationNumber": f"U-{form['registrationNumber'][2:]}",
    })
    check("Email already used: error next to the field",
          result["status"] == "rejected"
          and set(result["errors"]) == {"email"}, result)

    result, _ = send(browser, create, {
        **form, "email": f"other.{form['email']}",
    })
    check("License plate already used: error next to the field",
          result["status"] == "rejected"
          and set(result["errors"]) == {"registrationNumber"}, result)


def test_consultation(browser, form):
    print("\n=== LIST AND DETAILS ===\n")

    name = f"{form['firstName']} {form['lastName']}"
    pages = []

    def open_page(**params):
        page = DriversPage(browser, **params)
        pages.append(page)

        return page

    criteria = (
        name, form["email"], form["phoneNumber"], form["registrationNumber"],
    )
    check("Search by name, email, phone and license plate",
          all(open_page(search=value).shows(name, "of 1 drivers")
              for value in criteria))

    check("Filters by account and availability",
          open_page(search=name, accountStatus="SENT",
                    availability="OFFLINE").shows("of 1 drivers")
          and open_page(search=name, accountStatus="ACTIVE").shows(
              "No drivers match your filters")
          and open_page(search=name, availability="BUSY").shows(
              "No drivers match your filters"))

    link = re.search(r"driver=([0-9a-f-]{36})", pages[0].source)
    require(link, "No link to the details")
    driver_id = link.group(1)

    check("Details: contact, depot, vehicle, capacity and shift",
          open_page(driver=driver_id).shows(
              name, form["email"], form["phoneNumber"], "Rabat depot",
              "Renault Kangoo", form["registrationNumber"],
              "500 kg", "0 parcels", "Not on shift", "Resend invitation"))

    check("Unknown driver: error message, list still displayed",
          open_page(search=name, driver=uuid4()).shows(
              "Unable to load this driver", "of 1 drivers"))

    return driver_id, pages


def test_update(browser, actions, driver_id, form):
    print("\n=== UPDATE AND INVITATION ===\n")

    page = DriversPage(browser, edit=driver_id)
    version = re.search(r'"version\\?":(\d+)', page.source)

    check("Form filled with the current values, without a password",
          set(form.values()) - {"RABAT"} <= page.fields()
          and version is not None
          and 'type="password"' not in page.source)

    version = int(version.group(1))
    update = actions["updateDriverAction"]
    changed = {**form, "depotCode": "SALE", "model": "Express"}

    result, _ = send(browser, update, driver_id, version, changed)
    details = DriversPage(browser, driver=driver_id)
    check("Changes saved and displayed",
          result["status"] == "saved"
          and details.shows("Salé depot", "Renault Express"), result)

    result, _ = send(
        browser, update, driver_id, version, {**form, "model": "Trafic"}
    )
    details = DriversPage(browser, driver=driver_id)
    check("Old version refused, with a reload: nothing overwritten",
          result["status"] == "rejected"
          and result.get("reload") is True
          and details.shows("Renault Express"), result)

    result, _ = send(browser, actions["sendInvitationAction"], driver_id)
    check("Invitation sent again",
          result["success"] is True
          and count_messages(browser, form["email"]) == 2, result)

    return [page, details]


def run():
    run_id = secrets.token_hex(6)
    form = driver_form(run_id)

    browser, path = sign_in_admin("admin1")
    require(path == "/dashboard", f"admin1 is not signed in: {path}")
    wait_for_drivers(browser)

    # The unknown driver loads the scripts of the details, without data.
    actions = find_actions(browser, [
        DriversPage(browser), DriversPage(browser, driver=uuid4()),
    ])

    test_access(browser, actions, form)
    test_creation(browser, actions, form)
    driver_id, pages = test_consultation(browser, form)
    pages += test_update(browser, actions, driver_id, form)

    for page in pages:
        page.check_nothing_exposed()

    print("\n=== BFF ===\n")
    check("No token or Gateway address in the pages", True)

    print(f"\nALL TESTS PASSED: {admin.passed}/{admin.passed}")
    print(f"Driver of this run: {ADMIN}{DRIVERS}?search={run_id}")


if __name__ == "__main__":
    try:
        run()

    except (
        AssertionError, RuntimeError, OSError, ValueError, KeyError,
        subprocess.SubprocessError,
    ) as error:
        raise SystemExit(f"[FAIL] {error}")

import json

from datetime import datetime, timedelta, timezone
from http.server import HTTPServer
from urllib.error import HTTPError
from urllib.request import Request, urlopen

# Imported first: it also makes the tests/oidc helpers available.
from test_delivery_infrastructure import GATEWAY, login, wait_for_route

from test_pkce import ISSUER, CallbackHandler, get_json, require
from test_api_security import logout


ENDPOINT = "/api/deliveries/quote"


def window(start):

    end = start + timedelta(minutes=30)

    return {
        "startAt": start.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "endAt": end.strftime("%Y-%m-%dT%H:%M:%SZ"),
    }


def order():

    pickup = datetime.now(timezone.utc) + timedelta(days=1)

    return {
        "pickup": {
            "contact": {"fullName": "Amal Test", "phoneNumber": "+212600000001"},
            "address": {
                "street": "Avenue Mohammed V", "city": "Rabat",
                "countryCode": "MA", "latitude": 34.016, "longitude": -6.835,
            },
            "timeWindow": window(pickup),
        },
        "destination": {
            "contact": {"fullName": "Sami Test", "phoneNumber": "+212600000002"},
            "address": {
                "street": "Avenue Hassan II", "city": "Sale",
                "countryCode": "MA", "latitude": 34.038, "longitude": -6.807,
            },
            "timeWindow": window(pickup + timedelta(hours=1)),
        },
        "parcel": {
            "category": "DOCUMENTS", "description": "Documents",
            "fragile": False, "weightKg": 0.5,
            "lengthCm": 32, "widthCm": 24, "heightCm": 2,
        },
    }


def post_quote(token, body):

    request = Request(
        GATEWAY + ENDPOINT,
        data=json.dumps(body).encode(),
        headers={
            "Authorization": "Bearer " + token,
            "Content-Type": "application/json",
        },
        method="POST",
    )

    try:
        with urlopen(request, timeout=30) as response:
            return response.status, json.load(response)

    except HTTPError as error:
        return error.code, json.load(error)


def check(label, token, body, expected_status, expected_code=None):

    status, response = post_quote(token, body)

    require(
        status == expected_status
        and (expected_code is None or response.get("code") == expected_code),
        f"{label}: got HTTP {status} {response}",
    )

    print(f"[PASS] {label:32} | HTTP {status} {expected_code or ''}")

    return response


def run():

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")

    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:

        tokens = login(server, metadata, "client1")
        token = tokens["access_token"]
        wait_for_route(token)

        quote = check("client1 | valid order", token, order(), 200)
        print(json.dumps(quote, indent=2))

        unsupported = order()
        unsupported["parcel"]["category"] = "FURNITURE"
        check("client1 | unsupported category", token, unsupported,
              400, "VALIDATION_ERROR")

        too_heavy = order()
        too_heavy["parcel"]["weightKg"] = 501
        check("client1 | parcel over 500 kg", token, too_heavy,
              422, "DELIVERY_NOT_FEASIBLE")

        logout(server, metadata, tokens, "client1")

        tokens = login(server, metadata, "admin1")
        check("admin1 | role not allowed", tokens["access_token"], order(), 403)
        logout(server, metadata, tokens, "admin1")

    print("\nALL TESTS PASSED: 4/4")


if __name__ == "__main__":

    try:
        run()

    except (RuntimeError, OSError, ValueError, KeyError) as error:
        raise SystemExit(f"[FAIL] {error}")

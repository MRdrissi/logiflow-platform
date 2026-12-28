"""Run against an isolated local stack. Creates one synthetic cancelled delivery."""
import json
from http.server import HTTPServer
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4


def check(gateway, token, path, expected, data=None, key=None):
    headers = {"Authorization": "Bearer " + token, "Content-Type": "application/json"}
    if key is not None:
        headers["Idempotency-Key"] = str(key)
    request = Request(gateway + "/api/deliveries" + path,
                      data=json.dumps(data).encode() if data is not None else None,
                      headers=headers)
    try:
        response = urlopen(request, timeout=30)
    except HTTPError as error:
        response = error
    with response:
        if response.status != expected:
            raise AssertionError(f"{request.get_method()} {path}: {response.status}, expected {expected}")
        print(f"[PASS] {request.get_method()} {path} ({expected})")
        return json.load(response)


def client_flow(gateway, token, order):
    def call(*args):
        return check(gateway, token, *args)

    quote = call("/quote", 200, order)
    order = dict(order, quoteId=quote["quoteId"])
    key = uuid4()
    created = call("", 201, order, key)
    path = "/" + created["id"]
    if created["price"] != quote["price"] or call(path, 200) != created:
        raise AssertionError("Unexpected creation snapshot")
    if call("", 201, order, key) != created:
        raise AssertionError("Confirmation was not idempotent")
    page = call("?tab=ACTIVE&search=" + created["reference"], 200)
    if created not in page["content"]:
        raise AssertionError("Created delivery missing from ACTIVE")
    cancellation = {"expectedVersion": 1, "reason": "OTHER", "comment": "Integration test"}
    cancel_key = uuid4()
    cancelled = call(path + "/cancel", 200, cancellation, cancel_key)
    if cancelled != call(path + "/cancel", 200, cancellation, cancel_key):
        raise AssertionError("Cancellation was not idempotent")
    if call(path + "/cancel", 409, cancellation, uuid4())["code"] != "VERSION_CONFLICT":
        raise AssertionError("Stale cancellation must return VERSION_CONFLICT")
    if call("", 201, order, key) != created:
        raise AssertionError("Original confirmation changed after cancellation")
    history = call(path + "/history", 200)["events"]
    if [event["version"] for event in history] != [2, 1]:
        raise AssertionError("Wrong timeline")
    if cancelled["price"] != created["price"] or cancelled["status"] != "CANCELLED":
        raise AssertionError("Unexpected cancellation snapshot")
    return path, cancelled


def run():
    from test_delivery_infrastructure import GATEWAY, login, wait_for_route
    from test_delivery_quote import order
    from test_pkce import ISSUER, CallbackHandler, get_json
    from test_api_security import logout

    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    with HTTPServer(("127.0.0.1", 6062), CallbackHandler) as server:
        for username in ("client1", "admin1", "driver1"):
            tokens = login(server, metadata, username)
            token = tokens["access_token"]
            try:
                if username == "client1":
                    wait_for_route(token)
                    path, cancelled = client_flow(GATEWAY, token, order())
                elif username == "admin1":
                    if check(GATEWAY, token, path, 200) != cancelled:
                        raise AssertionError("Admin sees a different delivery")
                    check(GATEWAY, token, "", 403, {}, uuid4())
                else:
                    check(GATEWAY, token, path, 403)
            finally:
                logout(server, metadata, tokens, username)
    print("CQRS gateway checks passed")


if __name__ == "__main__":
    run()

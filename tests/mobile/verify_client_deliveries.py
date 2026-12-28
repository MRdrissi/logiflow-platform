"""SDA-97. Read existing cancelled deliveries through the local Gateway and Oracle.

From the repository root, with the test stack running:
    python -B tests/mobile/verify_client_deliveries.py LF-YYYYMMDD-NNNN

Supply one or more public references owned by client1. No delivery commands,
service restarts or browser access. Exit 0 for all checks, 1 for a failed
check, 2 for incomplete coverage (client2 missing) or invalid arguments.
"""
import argparse
import json
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlencode
from uuid import UUID

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests" / "admin"))

# Import the existing PKCE sign-in helper only. Never run the admin scenario.
from test_admin_deliveries import client_token, read_password  # noqa: E402
from test_delivery_infrastructure import GATEWAY, request  # noqa: E402
from test_pkce import ISSUER, check_access_token, get_json  # noqa: E402

BASE = GATEWAY + "/api/deliveries"


class CheckFailed(Exception):
    pass


def require(ok, message):
    if not ok:
        raise CheckFailed(message)


def get(path, token, expected, label):
    status, _, body = request(BASE + path, token=token, accept="application/json")
    require(status == expected, f"{label} returned HTTP {status}, expected {expected}")
    if status == 401:
        return None
    return json.loads(body)


def search(token, tab, reference):
    params = urlencode({"tab": tab, "search": reference, "page": 0, "size": 20})
    return get("?" + params, token, 200, f"{tab} search")


def expect_empty(page, label):
    require(page["totalElements"] == 0 and page["content"] == [],
            f"{label} should be empty")


def check_owner(token, subject, ref):
    page = search(token, "HISTORY", ref)
    require(page["totalElements"] == 1 and len(page["content"]) == 1,
            "Expected one HISTORY result. Check the reference and client1 ownership.")
    row = page["content"][0]
    require(row["reference"] == ref and row["clientId"] == subject,
            "Unexpected reference or owner")
    require(row["status"] == "CANCELLED" and row["version"] == 2,
            "Expected CANCELLED at version 2")
    delivery_id = str(UUID(row["id"]))
    expect_empty(search(token, "ACTIVE", ref), "Owner ACTIVE search")
    print("[PASS] client1 sees the cancelled delivery once in HISTORY and never in ACTIVE")

    detail = get("/" + delivery_id, token, 200, "Owner detail")
    fields = ("id", "reference", "clientId", "status", "version", "price")
    require(all(detail[k] == row[k] for k in fields), "List and detail disagree")
    require(bool((detail.get("cancellation") or {}).get("reason")),
            "Missing cancellation reason")
    history = get(f"/{delivery_id}/history", token, 200, "Owner history")
    require(history["deliveryId"] == delivery_id, "Wrong history ID")
    steps = [(e["type"], e["status"], e["version"]) for e in history["events"]]
    require(steps == [("DeliveryCancelled", "CANCELLED", 2),
                      ("DeliveryCreated", "REQUESTED", 1)], "Unexpected timeline")
    print("[PASS] Detail and list agree. Timeline shows cancellation v2 and creation v1")
    return delivery_id


def check_isolation(token, ref, delivery_id):
    expect_empty(search(token, "ALL", ref), "client2 search")
    for suffix in ("", "/history"):
        error = get(f"/{delivery_id}{suffix}", token, 404, "Other client read")
        require(error.get("code") == "DELIVERY_NOT_FOUND", "Unexpected error code")
    print("[PASS] client2 receives an empty list and HTTP 404 for detail and history")


def check_oracle(delivery_id, ref):
    # Obtain the configured password in memory. Do not pass it in command
    # arguments, store it on disk or echo SQL*Plus output on error.
    compose = ["docker", "compose"]
    config = subprocess.run(compose + ["config", "--format", "json"],
                            cwd=ROOT, capture_output=True, check=True, timeout=30)
    env = json.loads(config.stdout)["services"]["delivery-service"]["environment"]
    password = env["ORACLE_DELIVERY_PASSWORD"]
    require(password and not any(c in password for c in '"\r\n'),
            "Unsupported or missing Oracle delivery password")
    # Only canonical UUIDs and validated LF references enter this SELECT.
    sql = f"""SET DEFINE OFF
SET ECHO OFF
SET HEADING OFF
SET FEEDBACK OFF
SET PAGESIZE 0
WHENEVER OSERROR EXIT FAILURE
WHENEVER SQLERROR EXIT FAILURE
CONNECT LOGIFLOW_DELIVERY/"{password}"@//localhost:1521/FREEPDB1
SELECT 'SDA97_OK'
FROM DELIVERY_READ_MODEL d
WHERE d.DELIVERY_ID = '{delivery_id}' AND d.PUBLIC_REFERENCE = '{ref}'
  AND d.STATUS = 'CANCELLED' AND d.AGGREGATE_VERSION = 2
  AND (SELECT COUNT(*) FROM DELIVERY_EVENTS e
       WHERE e.DELIVERY_ID = d.DELIVERY_ID) = 2
  AND EXISTS (SELECT 1 FROM DELIVERY_EVENTS e WHERE e.DELIVERY_ID = d.DELIVERY_ID
              AND e.AGGREGATE_VERSION = 1 AND e.EVENT_TYPE = 'DeliveryCreated')
  AND EXISTS (SELECT 1 FROM DELIVERY_EVENTS e WHERE e.DELIVERY_ID = d.DELIVERY_ID
              AND e.AGGREGATE_VERSION = 2 AND e.EVENT_TYPE = 'DeliveryCancelled')
  AND (SELECT COUNT(*) FROM DELIVERY_COMMAND_RECEIPTS r
       WHERE r.DELIVERY_ID = d.DELIVERY_ID) = 2
  AND (SELECT COUNT(*) FROM DELIVERY_QUOTES q
       WHERE q.DELIVERY_ID = d.DELIVERY_ID) = 1
  AND EXISTS (SELECT 1 FROM DELIVERY_QUOTES q WHERE q.DELIVERY_ID = d.DELIVERY_ID
              AND q.PRICE_MAD = d.PRICE_MAD AND q.CLIENT_ID = d.CLIENT_ID);
EXIT
"""
    proc = subprocess.run(compose + ["exec", "-T", "oracle-db", "sqlplus",
                                    "-s", "-L", "/nolog"],
                          input=sql.encode(), cwd=ROOT, capture_output=True, timeout=60)
    require(proc.returncode == 0, "Oracle connection or query failed")
    require(proc.stdout.split().count(b"SDA97_OK") == 1,
            "Check the Oracle projection, events, receipts and consumed quote")
    print("[PASS] Oracle CANCELLED v2 | 2 events | 2 receipts | 1 quote | price retained")


def run():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("references", nargs="+", help="Cancelled delivery references")
    refs = list(dict.fromkeys(r.strip().upper() for r in parser.parse_args().references))
    if not all(re.fullmatch(r"LF-[0-9]{8}-[0-9]{4,20}", r) for r in refs):
        parser.error("Expected LF-YYYYMMDD-NNNN references")
    print("SDA-97 | Local API and Oracle |", datetime.now(timezone.utc).isoformat())
    get("", None, 401, "Anonymous list")
    print("[PASS] Anonymous request returns HTTP 401")
    metadata = get_json(ISSUER + "/.well-known/openid-configuration")
    require(metadata["issuer"] == ISSUER, "Unexpected local issuer")
    print("[CHECK] Local sign-in for client1")
    owner = client_token(metadata, "client1")
    subject = check_access_token(owner, "client1")["sub"]
    try:
        read_password("client2")
    except (AssertionError, RuntimeError, FileNotFoundError):
        other = None
        print("[SKIP] No client2 test password. Cross-client checks pending.")
    else:
        print("[CHECK] Local sign-in for client2")
        other = client_token(metadata, "client2")
        require(check_access_token(other, "client2")["sub"] != subject,
                "The test clients must have distinct identities")
    for ref in refs:
        print("[CHECK]", ref)
        delivery_id = check_owner(owner, subject, ref)
        if other is not None:
            check_isolation(other, ref, delivery_id)
        print("[CHECK] Oracle read model and command records")
        check_oracle(delivery_id, ref)
    if other is None:
        print("PARTIAL | Cross-client checks pending")
        return 2
    print(f"PASS | API and Oracle checks for {len(refs)} delivery reference(s)")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(run())
    except CheckFailed as exc:
        sys.exit(f"[FAIL] {exc}")
    except (AssertionError, RuntimeError, OSError, ValueError, KeyError, TypeError,
            IndexError, AttributeError, subprocess.SubprocessError) as exc:
        # Never include a response body, an OIDC callback URL or a password.
        sys.exit(f"[FAIL] {type(exc).__name__}. Check the last step and local configuration.")

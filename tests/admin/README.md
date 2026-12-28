# Admin Delivery Supervision Test

Integration test of US-02-05 with the real services: Next.js,
Keycloak, API Gateway, Delivery Service and Oracle. The mock
Gateway is not used.

## Prerequisites

- Python 3, Docker Desktop and a configured local `.env` file
- `OPENROUTESERVICE_API_KEY` in `.env`, for the real quotes
- Keycloak test users `client1`, `client2`, `driver1` and `admin1`,
  created by `keycloak-init`
- `KEYCLOAK_TEST_CLIENT2_PASSWORD` in `.env`, optional elsewhere
  but required by this test
- Port 6063 available (stop `npm run dev`)

## Execution

From the repository root:

```powershell
docker compose build admin
docker compose up -d admin
python -B .\tests\admin\test_admin_deliveries.py
```

No browser is needed: the script submits the Keycloak sign-in
form with the test passwords of `.env`. Passwords and tokens are
never printed or stored.

Each run adds 7 deliveries to the local database, which the API
does not delete. They share a unique street name, so earlier data
does not change the results.

The script stops the API Gateway, then starts it again, even when
a check fails.

## Coverage

| Area | Check |
|---|---|
| Access | Signed out, `client1` and `driver1` are refused and receive no delivery |
| Session | `admin1` receives an opaque HttpOnly cookie |
| List | Deliveries of both clients, pages and sort order |
| Filters | Search, client, status and creation dates |
| Details | Pending and cancelled deliveries, comment and history |
| Errors | Unknown delivery, Gateway stopped then started, expired session |
| BFF | No token or Gateway address in the pages |

### Expected result

```text
ALL TESTS PASSED: 25/25
```

## Not covered

- Browser interactions: filter window, typing in the search field
  and side panel animation.
- Token renewal is covered by `admin/tests/session-store.test.mjs`.
- The single retry after a `401` from the Gateway has no test.

# Admin Driver Management Test

Integration test of US-03-07 with the real services: Next.js, Keycloak,
API Gateway, Driver Service, Oracle and Mailpit. It signs in like the
test above, and sends the forms to the Server Actions of Next.js.

It needs the test users `client1`, `driver1` and `admin1`, and port 6063.
From the repository root:

```powershell
docker compose up -d --build --wait admin
python -B .\tests\admin\test_admin_drivers.py
```

Each run adds one driver, with its Keycloak account, which the API does
not delete.

| Area | Check |
|---|---|
| Access | Signed out, `client1` and `driver1` are refused, also for a direct creation |
| Creation | Invalid form, driver invited, email and license plate already used |
| Consultation | Search on four fields, filters, details, unknown driver |
| Update | Filled form without a password, changes saved, old version refused |
| Invitation | Sent again and received by Mailpit |
| BFF | No token or Gateway address in the pages |

### Expected result

```text
ALL TESTS PASSED: 17/17
```

Browser interactions are not covered: `Save changes` disabled without a
change, `Reload`, `Cancel`, notifications and panel animation.

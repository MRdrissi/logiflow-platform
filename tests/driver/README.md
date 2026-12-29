# Driver Service Infrastructure Tests

Validates `driver-service` on the running Docker Compose infrastructure:
Oracle, Eureka, API Gateway and roles.

The prerequisites are those of the [Delivery Service tests](../delivery/README.md),
with the Keycloak test users `admin1` and `driver1`. Stop Flutter Web first:
the script needs port 6062.

```powershell
python -B .\tests\driver\test_driver_infrastructure.py
```

Authenticate `admin1`, then `driver1`, in the browser.

| Area | Check | Expected |
|---|---|---|
| Oracle and Eureka | Health, registration and metadata | `UP` |
| Gateway and service | No token | 401 |
| `admin1` | Driver management | 200 |
| `admin1` | `/api/drivers/me` | 403 |
| `driver1` | Driver management | 403 |
| `driver1` | `/api/drivers/me` | 404, no driver profile |

```text
ALL TESTS PASSED: 10/10
```

Access tokens are never printed or stored.

## Driver creation, invitation and update

Requires `DRIVER_SERVICE_CLIENT_SECRET` in `.env`, Keycloak and Mailpit.

```powershell
python -B .\tests\driver\test_driver_invitation.py
```

Authenticate `admin1`. The script creates a new test driver through the Gateway, then checks
the invitation email, both duplicate email cases (409), a second invitation,
an email change with its new invitation and a version conflict (409).
The test driver stays in Oracle and Keycloak.

```text
ALL TESTS PASSED: 8/8
```

Open the email in [Mailpit](http://localhost:8025) to choose the driver's password.

## Driver list, details, own profile and shift

Same requirements as the previous script.

```powershell
python -B .\tests\driver\test_driver_profile.py
```

1. Authenticate `admin1`. The script creates a driver, then checks the search, a filter and the details.
2. When the script pauses, open the invitation in Mailpit and choose a password.
3. Press Enter and sign in with the email displayed by the script.

The script then checks that the first access activates the account, that the driver
can start and end a shift, and that they cannot open the list or the details (403).

```text
ALL TESTS PASSED: 10/10
```

## Assignment by hand

Requires `LOGIFLOW_ASSIGNMENT_ENABLED=true` in `.env` and a driver who has chosen a password.

```powershell
python -B .\tests\driver\driver_missions.py start driver@example.com
python -B .\tests\driver\driver_missions.py show driver@example.com
```

1. `start` begins the shift of the driver.
2. Create a delivery with a pickup in the city of the depot.
3. `show` displays the mission and its two stops. The delivery is `Scheduled` in the administration.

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
| `driver1` | `/api/drivers/me` | 404 until ST-03-02-05 |

```text
ALL TESTS PASSED: 10/10
```

Access tokens are never printed or stored.

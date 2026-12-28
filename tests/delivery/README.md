# Delivery Service Infrastructure Tests

Cross-component validation of the Delivery Service on the
running Docker Compose infrastructure: Oracle, Eureka,
API Gateway and Spring Security.

## Prerequisites

- Python 3, Docker Desktop and a configured local `.env` file
- Keycloak test users `client1` and `driver1`
- Local callback port 6062 available (stop Flutter Web)

Start the infrastructure from the repository root:

```powershell
docker compose up -d --wait
```

## Execution

```powershell
python -B .\tests\delivery\test_delivery_infrastructure.py
```

Authenticate `client1`, then `driver1`, in the browser.
The script reuses the PKCE helpers of [OIDC tests](../oidc/README.md).

## Coverage

| Area | Check | Expected |
|---|---|---|
| Oracle | Delivery Service health, including the DataSource | `UP` |
| Eureka | `DELIVERY-SERVICE` registration and metadata | `gateway-public=true`, `gateway-path=/api/deliveries/**` |
| Routing | Backend API path patterns | No overlap with `/api/deliveries/**` |
| Security | Gateway and service, missing or invalid token | 401 |
| Routing | `client1` through the Gateway, original path preserved | 200 |
| Security | `client1` direct service access | 200 |
| Routing | `client1` Gateway `/actuator/info` | 404 |
| Security | `driver1` through the Gateway and directly | 403 |

Endpoint: `/api/deliveries/discovery/test`. Security errors must
match the shared JSON contract and Bearer challenge.

### Expected result

```text
ALL TESTS PASSED: 12/12
```

The Gateway refreshes its registry periodically; the script waits
up to 90 seconds for the delivery route after startup.

Access tokens are never printed or stored.

## Real quote

Requires `OPENROUTESERVICE_API_KEY` in `.env`. Uses the real route provider.

```powershell
python -B .\tests\delivery\test_delivery_quote.py
```

Authenticate `client1`, then `admin1`. The script requests one valid quote, then checks
an unsupported category (400), a parcel over 500 kg (422) and the `ADMIN` role (403).

```text
ALL TESTS PASSED: 4/4
```

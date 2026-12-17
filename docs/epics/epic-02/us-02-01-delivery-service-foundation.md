# US-02-01 — Delivery Service Foundation

## 1. Objective

Provide `delivery-service` as the technical foundation of EPIC-02: a
containerized Spring Boot microservice with a dedicated Oracle schema,
independent Flyway migrations, Eureka registration, dynamic routing
through the API Gateway and independent JWT validation.

The public API is defined by the [Delivery Service Contract v2](../../contracts/delivery-service/v2.md)
and the client, administrator and driver SFDs in `docs/specifications/`.
The domain and Event Store are documented in
[US-02-02](us-02-02-delivery-event-sourcing.md).

## 2. Architecture

| Component | Local endpoint | Responsibility |
|---|---|---|
| Delivery Service (Spring MVC) | `http://localhost:6065` | Delivery domain, JDBC, Flyway, JWT and role validation |
| API Gateway | `http://localhost:6064` | Public entry point, dynamic routing, JWT and role validation |
| Backend API | `http://localhost:6060` | EPIC-01 identity and validation endpoints |
| Eureka | `http://localhost:8761` | Service registry |
| Keycloak | `http://localhost:6061` | OIDC token issuance (`smartdelivery` realm) |
| Oracle | `localhost:1521/FREEPDB1` | `LOGIFLOW_DELIVERY` schema |

```mermaid
flowchart LR
    C["Flutter / Next.js BFF"] -->|Bearer| G["API Gateway"]
    G -->|Registry| E["Eureka"]
    G -->|/api/deliveries/**| D["delivery-service"]
    D -->|Registration| E
    G -->|JWKS| K["Keycloak"]
    D -->|JWKS| K
    D -->|JDBC| O["Oracle LOGIFLOW_DELIVERY"]
    I["oracle-init"] -->|Provisioning| O
```

The service uses Java 17, Spring Boot 4.2.0 and Spring Cloud 2026.0.0.
The Docker image is built in two stages; the runtime runs as a non-root user.

## 3. Oracle Provisioning

The one-shot `oracle-init` container runs `infra/oracle/scripts/init-schemas.sh`
after Oracle becomes healthy. It provisions `LOGIFLOW_APP` and
`LOGIFLOW_DELIVERY` idempotently: users, quota and the privileges
`CREATE SESSION`, `CREATE TABLE` and `CREATE SEQUENCE`. Existing users
and data are preserved. See [Oracle Schema Provisioning](../../../infra/oracle/scripts/README.md).

`delivery-service` starts only after `oracle-init` completes successfully.
Flyway then owns the schema content:

| Migration | Content |
|---|---|
| `V1__initialize_delivery_schema.sql` | Verifies session user, current schema and PDB |
| `V2` to `V4` | Event Store, command receipts and reference sequence (US-02-02) |

Each service owns its schema and Flyway history. The Delivery Service
cannot access `LOGIFLOW_APP` objects.

## 4. Configuration

| Variable | Default (host) | Compose value |
|---|---|---|
| `DELIVERY_SERVER_PORT` | `6065` | `6065` |
| `ORACLE_DELIVERY_JDBC_URL` | `jdbc:oracle:thin:@//localhost:1521/FREEPDB1` | `...@//oracle-db:1521/FREEPDB1` |
| `ORACLE_DELIVERY_USERNAME` | `LOGIFLOW_DELIVERY` | `LOGIFLOW_DELIVERY` |
| `ORACLE_DELIVERY_PASSWORD` | None | From local `.env` |
| `EUREKA_SERVER_URL` | `http://localhost:8761/eureka/` | `http://discovery-server:8761/eureka/` |
| `KEYCLOAK_ISSUER_URI` | `http://localhost:6061/realms/smartdelivery` | Public issuer |
| `KEYCLOAK_JWK_SET_URI` | `http://localhost:6061/.../certs` | `http://keycloak:6061/.../certs` |

The required audience is `logiflow-api`. Only `health` is exposed by
Actuator, without details. Compose binds port 6065 to the loopback interface.

## 5. Dynamic Routing

The service registers in Eureka as `delivery-service` with:

| Metadata | Value |
|---|---|
| `gateway-public` | `true` |
| `gateway-path` | `/api/deliveries/**` |

The Gateway Discovery Locator creates the route automatically, without
any static route or service address. `StripPrefix=0` preserves the
original path.

To prevent route conflicts, the Backend API no longer advertises `/api/**`.
Its `gateway-path` lists its actual patterns:
`/api/me,/api/discovery/**,/api/client/**,/api/driver/**,/api/admin/**`.
The Gateway `GatewayPath` predicate splits comma-separated patterns and
delegates matching to the standard Path predicate. A single pattern
behaves exactly as before. Keep patterns non-overlapping across services.

`GET /api/deliveries/discovery/test` returns
`{"service":"delivery-service","status":"OK"}` to validate routing.

## 6. Security

The service is an OAuth2 Resource Server, like the Backend API
([US-01-04](../epic-01/us-01-04-api-gateway-security.md)): it validates
signature, issuer, audience and timestamps, converts the Keycloak realm
roles with `KeycloakRoleConverter`, runs statelessly and returns the
shared 401/403 JSON contract.

| Endpoint | No token | DRIVER | CLIENT | ADMIN |
|---|---:|---:|---:|---:|
| `/actuator/health` (service) | 200 | 200 | 200 | 200 |
| `/api/deliveries/**` | 401 | 403 | 200 | 200 |

The rule is enforced both by the Gateway and by the service, so direct
access to port 6065 cannot bypass it. Operation-level rules of contract
§7 (for example CLIENT-only creation) are added with the REST endpoints.
Other Actuator endpoints are neither exposed nor routed.

## 7. Automated Tests

| Suite | Location | Tests |
|---|---|---:|
| Delivery standard tests (domain, converter, context) | `backend/delivery-service` | 98 |
| `DeliverySecurityIT` (signed JWTs, local JWKS) | `backend/delivery-service` | 14 |
| Delivery Oracle integration tests | `backend/delivery-service` | 66 |
| `GatewayPathRoutePredicateFactoryTests` | `backend/api-gateway` | 10 |
| `GatewayRoutingTests` (includes delivery routing) | `backend/api-gateway` | 13 |
| Infrastructure script (Oracle, Eureka, Gateway, PKCE) | `tests/delivery` | 12 |

The infrastructure script is described in [Delivery Service Infrastructure Tests](../../../tests/delivery/README.md).

## 8. Validation Results

Developer-reported results:

| Validation | Result |
|---|---|
| Reproducible Compose startup, all services healthy | PASS |
| Delivery Service standard tests | 112/112 (incl. `DeliverySecurityIT`) |
| Delivery Service `*IT` (Oracle and security) | 80/80 |
| API Gateway tests | 103/103 |
| Backend API tests (excluding Oracle) | 83/83 |
| Infrastructure script | 12/12 |

### Commands

```powershell
docker compose up -d --build --wait
docker compose ps

Push-Location backend/api-gateway
.\mvnw.cmd "-Dtest=*Tests,*IT" test
Pop-Location

python -B .\tests\delivery\test_delivery_infrastructure.py
```

Oracle integration tests read the local password without displaying it:

```powershell
$env:ORACLE_DELIVERY_PASSWORD = ((Get-Content .env |
    Where-Object { $_ -match '^ORACLE_DELIVERY_PASSWORD=' }) -replace '^ORACLE_DELIVERY_PASSWORD=', '')

Push-Location backend/delivery-service
try {
    .\mvnw.cmd "-Dtest=*IT" test
} finally {
    Pop-Location
    Remove-Item Env:ORACLE_DELIVERY_PASSWORD
}
```

After startup, the Gateway may need up to a minute to refresh its
registry before the delivery route becomes available.

## 9. Screenshots

Evidence is available in the [screenshots directory](../../screenshots/epic-02/us-02-01/):

- [Container health](../../screenshots/epic-02/us-02-01/01-delivery-service-container-health.png)
- [Centralized Oracle provisioning](../../screenshots/epic-02/us-02-01/02-oracle-centralized-provisioning.png)
- [Oracle schema isolation](../../screenshots/epic-02/us-02-01/03-delivery-oracle-schema-isolation.png)
- [Oracle integration tests](../../screenshots/epic-02/us-02-01/04-delivery-oracle-integration-tests.png)
- [Eureka registration](../../screenshots/epic-02/us-02-01/05-eureka-delivery-service-registered.png)
- [Gateway security responses](../../screenshots/epic-02/us-02-01/06-gateway-delivery-security-responses.png)
- [Infrastructure tests](../../screenshots/epic-02/us-02-01/07-delivery-infrastructure-tests.png)

## 10. Implementation References and Limitations

| Subtask | Commit | Contribution |
|---|---|---|
| ST-02-01-01 | `335b972`, `597ebda`, `fb91a88` | Architecture, contracts v2 and SFDs |
| ST-02-01-02 | `5d32eaf` | Service initialization and containerization |
| ST-02-01-03 | `771ee98` | Centralized Oracle provisioning, JDBC and Flyway |
| ST-02-01-04 | `dc7492f` | Eureka, dynamic routing and JWT security |
| ST-02-01-05 | `ac45d1a` | Infrastructure integration validation |

- `/api/deliveries/discovery/test` is a validation endpoint, like the
  Backend API `/api/discovery/test`.
- Contract §8 requires `Idempotency-Key` in the Gateway CORS allowed
  headers; it is added with the create and cancel endpoints.
- The setup targets local development: HTTP Keycloak and published
  service ports. Never commit credentials or tokens.

## 11. Conclusion

`delivery-service` runs on its own Oracle schema, registers in Eureka,
is reached through the Gateway without static routes and independently
enforces JWT validation and role rules. EPIC-02 business endpoints can
build on this foundation.

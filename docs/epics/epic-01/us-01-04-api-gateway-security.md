# US-01-04 — API Gateway & Backend Security

## 1. Objective

Provide a single public API entry point, dynamic microservice discovery,
centralized authentication and consistent role-based authorization.
Validate the security boundary both through the Gateway and through
direct Backend API access.

Implementation reference: `f5647ce` (ST-01-04-08).

## 2. Architecture

The Java services use Java 17, Spring Boot 4.2.0 and Spring Cloud
2026.0.0. Docker Compose connects the infrastructure through `sda-net`.

| Component | Default local endpoint | Responsibility |
|---|---|---|
| API Gateway (WebFlux) | `http://localhost:6064` | Public API routing, CORS, JWT and role validation |
| Backend API (Spring MVC) | `http://localhost:6060` | Independent JWT and role validation, API endpoints, JDBC and Flyway |
| Eureka Discovery Server | `http://localhost:8761` | Service registry and discovery |
| Keycloak 26.8.2 | `http://localhost:6061` | Identity management and OIDC token issuance |
| Oracle Database | `localhost:1521/FREEPDB1` | Business data |
| Flutter Web | `http://localhost:6062` | CLIENT and DRIVER application |
| Next.js Admin | `http://localhost:6063` | ADMIN application and server-side authentication |

The frontends run separately from Compose. Keycloak uses its own
PostgreSQL database, not Oracle.

```mermaid
flowchart TD
    F["Flutter Mobile / Web"]
    N["Next.js browser"]
    B["Next.js server"]
    K["Keycloak"]
    G["API Gateway"]
    A["Backend API"]
    E["Eureka"]
    O["Oracle"]
    P["PostgreSQL"]
    F -->|OIDC| K
    F -.->|Bearer API calls| G
    N -->|HttpOnly session| B
    B -->|OIDC| K
    B -.->|BFF business API calls| G
    G -->|Original path and Bearer| A
    G -->|Registry| E
    A -->|Registration| E
    G -->|JWKS| K
    A -->|JWKS| K
    A -->|JDBC| O
    K --> P
```

Dashed arrows represent the frontend business API access strategy defined
in [Project Specifications](../../specs.md). At the reference commit,
Flutter implements OIDC session management and exposes an access token
and Gateway base URL; Next.js implements OIDC, server-side sessions and
ADMIN access protection. Business API calls from those frontends are
not yet implemented. The backend security path is validated independently
by the HTTP integration and end-to-end tests.

## 3. Service Discovery and Dynamic Routing

`logiflow-discovery-server` runs Eureka in standalone mode
(no self-registration or registry fetching). Both `logiflow-api` and
`logiflow-api-gateway` register with Eureka and fetch its registry.
Inside Compose they use `http://discovery-server:8761/eureka/`.

The Gateway Discovery Locator creates load-balanced routes from
discovered services. Public exposure requires both metadata conditions:

| Metadata | Backend API | API Gateway |
|---|---|---|
| `gateway-public` | `true` | `false` |
| `gateway-path` | `/api/**` | Not configured |

- The inclusion expression requires `gateway-public == 'true'` and
  a non-null `gateway-path`.
- The Path predicate uses the advertised pattern; `StripPrefix=0`
  preserves the original request path.
- The original `Authorization: Bearer <access-token>` header is forwarded
  unchanged on authorized requests.
- No static service addresses or service-name prefixes are needed in API URLs.
- Services without public metadata are not automatically routed.
  Downstream Actuator endpoints are outside the API path pattern.

Example: `GET /api/discovery/test` with a valid access token is routed to
the Backend API and returns `{"service":"logiflow-api","status":"OK"}`.

Routing metadata does not grant authorization. Keep public path patterns
non-overlapping and consistent across instances. The current Backend API
owns `/api/**`; split that namespace deliberately when adding services.

## 4. Authentication and JWT Validation

### OIDC clients

Keycloak authenticates users and issues tokens in the `smartdelivery`
realm. All three application clients use Authorization Code Flow with
PKCE S256. Implicit Flow, Direct Access Grants and Service Accounts
are disabled.

| Client | Type | Registered login redirect URI(s) |
|---|---|---|
| `flutter-mobile` | Public | `com.logiflow.mobile:/oauth2redirect` |
| `flutter-web` | Public | `http://localhost:6062/auth/callback`, `http://localhost:6062/redirect.html` |
| `nextjs-admin` | Confidential | `http://localhost:6063/api/auth/callback/keycloak` |

Flutter selects the client and redirect URI according to the platform.
Next.js performs the code exchange server-side with confidential client
authentication, keeps tokens in its in-memory session store and sends
only an opaque HttpOnly session cookie to the browser. Shared session
storage is required before horizontal scaling. Never send the Next.js
client secret to the browser.

| Token | Purpose |
|---|---|
| Access token | Bearer credential for the Gateway and Backend API |
| ID token | OIDC identity information for the client; not an API credential |
| Refresh token | Obtain a new access token from Keycloak; never send to business APIs |

The initialization script assigns the `logiflow-api-audience` default
client scope to all three frontend clients. Its mapper adds
`logiflow-api` to access token audiences, not ID token audiences.
See [Keycloak & Identity Management](us-01-02-keycloak-identity-management.md)
and [Keycloak synchronization](../../../infra/keycloak/scripts/README.md).

### Resource Server configuration

Both Java services use Spring Security OAuth2 Resource Server with JWT.
The framework validates the signature against public signing keys,
the issuer (`iss`), required audience (`aud`, containing `logiflow-api`),
expiration (`exp`) and not-before (`nbf`) timestamps when present,
with the framework's clock-skew tolerance. The local signed-JWT tests
exercise these checks, including wrong and missing audiences.

| Setting | Host development | Docker Compose |
|---|---|---|
| `KEYCLOAK_ISSUER_URI` | `http://localhost:6061/realms/smartdelivery` | Same public issuer by default |
| `KEYCLOAK_JWK_SET_URI` | `http://localhost:6061/realms/smartdelivery/protocol/openid-connect/certs` | `http://keycloak:6061/realms/smartdelivery/protocol/openid-connect/certs` |
| Required audience | `logiflow-api` | `logiflow-api` |

The issuer must match the token's `iss` exactly. The JWKS URI is the
network-reachable location used to retrieve public keys; it need not
use the same hostname as the issuer. Compose derives the public issuer
from `KEYCLOAK_HOST` and `KEYCLOAK_PORT`. JWKS retrieval avoids calling
Keycloak to authenticate each API request.

### Authenticated request flow

```mermaid
sequenceDiagram
    participant C as OIDC client
    participant K as Keycloak
    participant G as Gateway
    participant A as Backend API
    participant E as Eureka
    C->>K: Authorization request with PKCE challenge
    K-->>C: Authorization code after login
    C->>K: Exchange code and PKCE verifier
    K-->>C: Access, ID and refresh tokens
    Note over G,A: Retrieve public keys from Keycloak JWKS as needed
    C->>G: GET /api/me with Bearer access token
    G->>G: Validate JWT and access rules
    alt Authentication or authorization fails
        G-->>C: HTTP 401 or 403
    else Authorized
        G->>E: Resolve service via registry (cached)
        G->>A: Forward original request and Bearer token
        A->>A: Independently validate JWT and access rules
        alt Backend rejects request
            A-->>G: HTTP 401 or 403
        else Backend accepts request
            A-->>G: HTTP 200 identity response
        end
        G-->>C: Backend response
    end
```

The OIDC client represents Flutter or the Next.js server, not the
Next.js browser. The registry and signing keys can be cached; the
diagram does not imply a remote lookup for each request.

## 5. Authorization and Defense in Depth

Keycloak assigns independent, non-composite realm roles. Both
Resource Servers convert `realm_access.roles` through their
`KeycloakRoleConverter` and independently enforce their `SecurityConfig`.

| JWT claim | Spring Security authority |
|---|---|
| Realm role `CLIENT` | `ROLE_CLIENT` |
| Realm role `DRIVER` | `ROLE_DRIVER` |
| Realm role `ADMIN` | `ROLE_ADMIN` |
| OAuth2 scope `openid` | `SCOPE_openid` |
| OAuth2 scope `ADMIN` | `SCOPE_ADMIN` (not an administrator role) |

Only the three exact business role names are mapped. Unknown,
technical or malformed roles and client roles under `resource_access`
do not grant business authorities. Scope authorities are retained
separately; duplicate authorities are removed.

Both services are stateless. The Servlet API uses
`SessionCreationPolicy.STATELESS`; the reactive Gateway uses no-op
security context storage and request cache. CSRF is disabled for
these Bearer-token resource servers (not the Next.js session layer).

### Authorization matrix

Expected status for GET requests, assuming a healthy service and valid
JWTs for the authenticated columns. Role columns represent single-role users.

| Endpoint | No token | No business role | CLIENT | DRIVER | ADMIN |
|---|---:|---:|---:|---:|---:|
| `/actuator/health` (local to each service) | 200 | 200 | 200 | 200 | 200 |
| `/api/discovery/test` | 401 | 200 | 200 | 200 | 200 |
| `/api/me` | 401 | 200 | 200 | 200 | 200 |
| `/api/client/test` | 401 | 403 | 200 | 403 | 403 |
| `/api/driver/test` | 401 | 403 | 403 | 200 | 403 |
| `/api/admin/test` | 401 | 403 | 403 | 403 | 200 |

`/api/me` returns the JWT subject, preferred username and sorted, unique
business roles (empty for a user without business roles). ADMIN does not
inherit CLIENT or DRIVER permissions; multiple roles combine their access.

The health, liveness and readiness paths are permitted without
authentication; actual availability depends on Actuator configuration.
All other requests require authentication unless explicitly permitted.
Future sensitive endpoints must receive explicit role rules at both
levels. Direct access to the API on port 6060 cannot bypass those rules.

## 6. Security Error Responses

| Status | Meaning |
|---|---|
| HTTP 401 Unauthorized | Missing or invalid authentication, including expired or incorrectly signed tokens |
| HTTP 403 Forbidden | Authenticated caller lacks the required authority |

Each service implements a `SecurityErrorHandler`:

| Backend API (Servlet) | API Gateway (WebFlux) |
|---|---|
| `AuthenticationEntryPoint`, `AccessDeniedHandler` | `ServerAuthenticationEntryPoint`, `ServerAccessDeniedHandler` |
| Writes UTF-8 JSON to the servlet response | Writes UTF-8 JSON reactively, deferring response completion |

Both delegate to Spring Security's Bearer handlers first to preserve
the OAuth2 status and `WWW-Authenticate` challenge. The Gateway uses
a response decorator so the JSON can be written before the response is
committed. Both register the handlers for security exceptions and
Resource Server failures.

Examples from the implemented response contract (whitespace normalized):

**401 — missing access token**

```http
HTTP/1.1 401 Unauthorized
WWW-Authenticate: Bearer
Content-Type: application/json

{"status":401,"error":"UNAUTHORIZED","message":"Authentication required or invalid token"}
```

An invalid token returns the same JSON with an OAuth2 Bearer challenge
containing `error="invalid_token"`.

**403 — insufficient business role**

```http
HTTP/1.1 403 Forbidden
Content-Type: application/json

{"status":403,"error":"FORBIDDEN","message":"Access denied"}
```

Any Bearer challenge produced by the framework for access denial is
also preserved. These examples omit other response headers.
The three-field JSON contract applies to security-handler 401/403
responses, not arbitrary application errors or CORS rejections.

## 7. CORS

`CorsConfig` registers a reactive `CorsWebFilter` at highest precedence
for `/api/**`, before authentication and authorization. No duplicate
downstream CORS policy is required.

| Policy | Configuration |
|---|---|
| Allowed origins | `CORS_ALLOWED_ORIGINS` (default `http://localhost:6062`) |
| Methods | GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS |
| Request headers | Authorization, Content-Type, Accept |
| Cross-origin credentials | Disabled |
| Preflight cache | 3600 seconds |

A valid preflight is answered without a JWT. A rejected preflight
returns 403 without `Access-Control-Allow-Origin`, before the security
error handler. For requests from an allowed origin, the CORS filter
sets response headers before Spring Security generates its JSON errors.
The browser can therefore consume 401/403 responses from the security
handlers. `WWW-Authenticate` is retained on the HTTP response but
is not explicitly exposed to cross-origin JavaScript.

Next.js at port 6063 is not in the default allowlist: its browser must use
its same-origin BFF, which is not subject to browser CORS when calling the
Gateway server-to-server. CORS does not replace JWT authorization.

## 8. Tests and Validation

Component tests follow the [Testing Conventions](../../conventions/tests.md).
Standard tests and security integration tests are independent of external
infrastructure; signed JWTs and JWKS are generated locally by
`TestJwtIssuer`. Oracle integration tests require a running database.

| Test class | Backend API | Gateway | Coverage |
|---|---:|---:|---|
| `ApiApplicationTests` / `ApiGatewayApplicationTests` | 1 | 1 | Application context |
| `KeycloakRoleConverterTests` | 27 | 27 | Role filtering, malformed claims, scopes and duplicates |
| `JwtValidationIT` | 9 | 9 | JWT signature, issuer, audience, timestamps and HTTP JWKS |
| `KeycloakRoleMappingIT` | 13 | 13 | Real JWT decoding and authority mapping |
| `IdentityControllerIT` | 33 | — | Identity, RBAC and standardized security errors |
| `GatewayAuthorizationIT` | — | 30 | RBAC, security errors, preserved path/token and no forwarding on rejection |
| `GatewayRoutingTests` | — | 9 | Discovery routing, internal-service isolation, CORS |
| **Total** | **83** | **89** | |

The routing tests use a simulated backend and JWT decoder with a
narrower `/api/discovery/**` fixture; the authorization integration
tests use signed JWTs and the `/api/**` route. The Oracle tests
(`OracleConnectionIT`, `PersistenceValidationIT`, `OracleTransactionIT`)
cover connectivity, persistence and transactions (6 cases).

### Reported automated results

| Suite | Passed |
|---|---:|
| Backend API (excluding Oracle ITs) | 83/83 |
| API Gateway | 89/89 |
| Oracle integration | 6/6 |
| Keycloak E2E HTTP checks | 46/46 |
| **Total** | **224/224** |

These are developer-reported validation results, not a new test run
performed during documentation. The Keycloak E2E script uses real tokens
and interactive browser login for each test user; its HTTP assertions
are automated. It covers direct and Gateway access, missing/invalid
tokens, ID-token rejection, RBAC, identity, JSON and 401 Bearer challenges.
See [OIDC and API Security Tests](../../../tests/oidc/README.md).

### Reported manual CORS checks

| Scenario | Observed result |
|---|---|
| Preflight from allowed Flutter Web origin | HTTP 200 |
| Preflight from unauthorized origin | HTTP 403 |
| Flutter Web origin, request without JWT | HTTP 401, standardized JSON and appropriate CORS header |

These three manual checks are separate from the 224 automated checks.

## 9. Execution

Run commands in PowerShell from the repository root with Docker Desktop,
Java 17 and Python 3 available. Create `.env` from `.env.example` only if
absent, and configure the required local credentials without printing them.

### Start the infrastructure

For a new Oracle volume, initialize the application schema before the API:

```powershell
docker compose up -d --wait --wait-timeout 900 oracle-db
docker compose exec -T oracle-db bash /opt/logiflow/oracle/scripts/init-schema.sh
```

Start all services and wait for the one-shot Keycloak synchronization:

```powershell
docker compose up -d
docker compose wait keycloak-init
docker compose ps -a
docker compose logs keycloak-init
```

Expect `keycloak-init` to exit successfully (0) and the long-running
services to become healthy. See the [Oracle Integration](us-01-03-oracle-integration.md)
guide for schema and migration details.

### Check services

```powershell
curl.exe -fsS http://localhost:6064/actuator/health
curl.exe -fsS http://localhost:6060/actuator/health
curl.exe -fsS http://localhost:8761/actuator/health
curl.exe -fsS http://localhost:6061/realms/smartdelivery/.well-known/openid-configuration
curl.exe -i http://localhost:6064/api/me
```

Health endpoints should report UP. Open `http://localhost:8761` to
verify that the API and Gateway are registered. The last command should
return the standardized 401 response without an access token.

### Run Java test suites

Maven's standard test run does not select `*IT.java`. Select the
integration tests explicitly; do not include the Oracle tests when
running the infrastructure-independent Backend API suite.

```powershell
Push-Location backend/api
.\mvnw.cmd "-Dtest=ApiApplicationTests,KeycloakRoleConverterTests,JwtValidationIT,KeycloakRoleMappingIT,IdentityControllerIT" test
Pop-Location

Push-Location backend/api-gateway
.\mvnw.cmd "-Dtest=*Tests,*IT" test
Pop-Location
```

For Oracle, ensure the database and schema are ready and use the local
application password from `.env` (without displaying it):

```powershell
$env:ORACLE_APP_PASSWORD = ((Get-Content .env |
    Where-Object { $_ -match '^ORACLE_APP_PASSWORD=' }) -replace '^ORACLE_APP_PASSWORD=', '')

Push-Location backend/api
try {
    .\mvnw.cmd "-Dtest=OracleConnectionIT,PersistenceValidationIT,OracleTransactionIT" test
} finally {
    Pop-Location
    Remove-Item Env:ORACLE_APP_PASSWORD
}
```

### Run the Keycloak E2E suite

Ensure the API, Gateway, Eureka and Keycloak are ready, synchronization
has succeeded and callback port 6062 is free (stop Flutter Web if running).

```powershell
python -B .\tests\oidc\test_api_security.py
```

Authenticate each requested test user in the browser.
Expected result: `ALL TESTS PASSED: 46/46`.
See [OIDC tests](../../../tests/oidc/README.md) for separate PKCE checks.

### Troubleshooting

| Symptom | Check |
|---|---|
| Healthy Gateway, missing API route | Eureka registration, metadata and registry refresh; check `gateway-path` and route conflicts |
| 401 with a login token | Use the access token, not ID token; check issuer, audience, expiry, not-before and JWKS connectivity |
| 403 on a role-specific endpoint | Verify the exact realm role; scopes and technical roles do not grant access |
| CORS 403 | Check the exact origin against the allowlist and requested method/headers |
| API fails to start | Oracle health, initialized schema, local credentials and Flyway migrations |
| Audience missing from access tokens | Check `keycloak-init` logs and synchronize the audience scope; obtain a new token |
| E2E callback fails | Free port 6062, use the registered redirect URI and default script endpoints |

The local E2E scripts assume ports 6060, 6061, 6062 and 6064.
Compose currently fixes the internal JWKS port at 6061 even though
`KEYCLOAK_PORT` also controls Keycloak's listening port. Changing that
port requires aligning JWKS configuration and client URLs.

## 10. Implementation References and Limitations

| Subtask | Commit | Contribution |
|---|---|---|
| ST-01-04-01 | `ad2b679` | Gateway foundation |
| ST-01-04-09 | `a77b198` | Standalone Eureka and Compose integration |
| ST-01-04-10 | `15f86f1` | Metadata-driven discovery and routing |
| ST-01-04-07 | `7063861` | Centralized CORS |
| ST-01-04-02 | `a9dfd11` | OAuth2 Resource Servers |
| ST-01-04-03 | `5dd0a62` | JWT integrity and API audience |
| ST-01-04-04 | `d24d03b` | Keycloak role conversion |
| ST-01-04-05 | `ddddde4` | Identity and role validation endpoints |
| ST-01-04-06 | `c5d8e03` | RBAC, security errors and API route expansion |
| ST-01-04-08 | `f5647ce` | Keycloak E2E security validation |

The current setup is for local development: Compose publishes the
Backend API port for direct validation, Keycloak uses HTTP development
mode and the Gateway/Eureka/Keycloak host bindings are loopback-only.
Use HTTPS, appropriate network isolation and production identity/session
configuration before deployment. Do not expose new sensitive endpoints
without explicit authorization rules.

Keep credentials, raw JWTs, authorization codes and local environment
files out of Git. Validation evidence for this documentation is textual;
no new screenshots are required.

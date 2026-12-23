# EPIC-01 — Application Foundation

Technical foundation of LogiFlow: infrastructure, authentication, API
access and the client, driver and administration applications.

## Architecture

```mermaid
flowchart LR
    F["Flutter Web :6062"]
    N["Next.js Admin BFF :6063"]
    K["Keycloak :6061"]
    G["API Gateway :6064"]
    E["Eureka :8761"]
    A["Backend API :6060"]
    P[("PostgreSQL")]
    O[("Oracle :1521")]

    F -->|OIDC + PKCE| K
    N -->|OIDC + PKCE| K
    F -->|Bearer token| G
    N -->|Bearer token| G
    G --> A
    G -.-> E
    A -.-> E
    K --- P
    A --- O
```

## User Stories

| User story | Documentation |
|---|---|
| US-01-01 | [Monorepo & Docker Compose](us-01-01-monorepo-infrastructure.md) |
| US-01-02 | [Keycloak identity management](us-01-02-keycloak-identity-management.md) |
| US-01-03 | [Oracle integration](us-01-03-oracle-integration.md) |
| US-01-04 | [API Gateway & backend security](us-01-04-api-gateway-security.md) |
| US-01-05 | [Flutter application](us-01-05-flutter-authentication.md) |
| US-01-06 | [Next.js administration](us-01-06-nextjs-admin-authentication.md) |
| US-01-07 | [Integration validation & CI pipeline](us-01-07-ci-pipeline.md) |

## Startup

Create `.env` from `.env.example` if it does not exist and fill in the
empty values:

| Variables | Format |
|---|---|
| `KEYCLOAK_TEST_*_PASSWORD`, `ORACLE_APP_PASSWORD` | 64 lowercase hexadecimal characters |
| `NEXTJS_ADMIN_CLIENT_SECRET` | At least 32 letters, digits, `-` or `_` |
| `NEXTJS_ADMIN_TRANSACTION_SECRET` | 32 random bytes encoded in base64url |

For a new Oracle volume only, initialize the application schema:

```powershell
docker compose up -d --wait oracle-db
docker compose exec -T oracle-db bash /opt/logiflow/oracle/scripts/init-schema.sh
```

Start the platform:

```powershell
docker compose up -d --build
docker compose ps -a
```

Expected result: 8 `healthy` containers, and `keycloak-init` exited
with code 0. `docker compose down -v` deletes all stored data.

## Demonstration

| Step | Action | Expected result |
|---|---|---|
| 1 | Sign in to `http://localhost:6062` with `client1` | Client dashboard, CLIENT role verified in Account |
| 2 | Sign out, then sign in with `driver1` | Driver dashboard |
| 3 | Sign out, then sign in to `http://localhost:6063` with `admin1` | Administration dashboard, ADMIN role verified in Account |
| 4 | Sign out, then sign in to `http://localhost:6063` with `client1` | Access denied |
| 5 | Run `curl.exe -i http://localhost:6064/api/me` | HTTP 401 |

The test passwords are the `KEYCLOAK_TEST_*_PASSWORD` values of `.env`.

## Limitations

- The Oracle schema is initialized manually on a new volume. EPIC-02
  automates this step with the `oracle-init` service.
- Local URLs use HTTP. HTTPS is required outside local development.
- Native Android and iOS validation is deferred.
- Next.js sessions are stored in memory and end when the server restarts.

# US-01-06 — Next.js Administration & BFF Authentication

## 1. Objective

Provide the administration application with Keycloak authentication,
server-side sessions, ADMIN-only access and authenticated calls to the
backend through the API Gateway, following the BFF pattern.

Implementation reference: `c885b1a` (ST-01-06-07), completed by the
containerization of ST-01-06-08.

## 2. Architecture

| Component | Configuration |
|---|---|
| Next.js / React | 16.5.0 / 19.3.1 |
| OIDC library | `openid-client` 6 |
| Web URL | `http://localhost:6063` |
| OIDC client | `nextjs-admin` (confidential) |
| Runtime image | `node:24-alpine` |

```mermaid
flowchart LR
    B["Browser"]
    N["Next.js BFF :6063"]
    K["Keycloak :6061"]
    G["API Gateway :6064"]
    A["Backend API"]
    B -->|HttpOnly session cookie| N
    B -->|Login page| K
    N -->|OIDC tokens| K
    N -->|Bearer token| G
    G --> A
```

The browser never calls the API Gateway and never receives a token.

Main source folders in `admin/src/`:

| Folder | Responsibility |
|---|---|
| `app/` | Pages and authentication route handlers |
| `components/` | Layout and shared interface components |
| `lib/auth/` | OIDC, session, renewal and ADMIN authorization |
| `lib/api/` | Server-side Gateway client |
| `lib/config/` | Validated OIDC configuration |

## 3. Authentication and Session

- Authorization Code Flow with PKCE S256 and a client secret kept on
  the server.
- Tokens are stored in server memory. The browser only receives an
  opaque identifier in an HttpOnly cookie.
- A session lasts 30 minutes at most. Expired access tokens are renewed
  on the server without extending it.
- Concurrent requests share a single renewal.
- Sign-out removes the local session, then ends the Keycloak session
  from the server. The ID token never appears in a browser URL.

| Situation | Result |
|---|---|
| Session expired or ended in Keycloak | Sign-in page with an expiration message |
| Sign-in cancelled or failed | Sign-in page with an error message |
| Keycloak unavailable | Sign-in page with a service message |
| Keycloak unavailable during sign-out | Local session ended, warning displayed |

## 4. Administrator Authorization

Only the `ADMIN` realm role opens the dashboard. Other accounts are
redirected to the access-denied page.

The role is read from an access token verified with the Keycloak JWKS.
It is checked at sign-in, at each token renewal and on each dashboard page.

## 5. API Access

The Account page calls `GET /api/me` from the server and displays the
username and roles verified by the backend.

| Situation | Behavior |
|---|---|
| Gateway unreachable or 10-second timeout | Network error with retry |
| HTTP 401 | One token renewal and one retry |
| HTTP 403 | Access denied message |
| Other status or invalid response | Service unavailable message with retry |

An API failure does not sign the administrator out.

## 6. Containerization

The multi-stage `admin/Dockerfile` installs the locked dependencies, runs
the tests, builds Next.js in standalone mode and copies only the required
files into a non-root image.

| Variable | Purpose |
|---|---|
| `NEXTJS_ADMIN_CLIENT_SECRET` | Client secret, applied to Keycloak by `keycloak-init` |
| `NEXTJS_ADMIN_TRANSACTION_SECRET` | Encryption key of the temporary OIDC transaction |
| `OIDC_INTERNAL_URL` | Keycloak address used by the server inside Docker |
| `ALLOW_LOCAL_HTTP` | Allows HTTP in production mode, on localhost only |

The two secrets come from the root `.env` when the container starts. They
are not part of the image.

> **Note for the team:** `NEXTJS_ADMIN_CLIENT_SECRET` and
> `NEXTJS_ADMIN_TRANSACTION_SECRET` are required in every root `.env`.
> Without them, all `docker compose` commands fail, including on branches
> synchronized with EPIC-01 such as `epic/02-delivery-management`.
> See the [admin README](../../../admin/README.md) to generate them.

## 7. Execution

Run from the repository root. After creating a new Oracle volume,
initialize its schema first, as described in
[Oracle Integration](us-01-03-oracle-integration.md).

```powershell
docker compose up -d --build --wait admin api
```

Open `http://localhost:6063` and sign in with `admin1`.

Port 6063 is shared with `npm run dev`. Stop the container before using it:

```powershell
docker compose stop admin
```

See the [admin README](../../../admin/README.md) for local development.

## 8. Validation

### Automated tests

```powershell
cd admin
npm run lint
npm run typecheck
npm test
```

The 36 tests cover the session store, token renewal, roles,
configuration, error messages and the Gateway client. They
do not call Keycloak or the Gateway.

### Manual validation

| Scenario | Environment | Result |
|---|---|---|
| Keycloak login and HttpOnly session cookie | `npm run dev` | PASS |
| ADMIN dashboard, other roles denied | `npm run dev` | PASS |
| `/api/me` identity, no browser call to the Gateway | `npm run dev` | PASS |
| Gateway unavailable | `npm run dev` | PASS |
| Session expired message | `npm run dev` | PASS |
| Container health, no secret in the image history | Docker | PASS |
| Login, `/api/me` identity and sign-out | Docker | PASS |

Not validated manually: token renewal against the real Keycloak after
5 minutes (covered by unit tests with a simulated exchange) and the
interface messages displayed when Keycloak is unavailable.

### Evidence

- [HttpOnly session cookie](../../screenshots/epic-01/us-01-06/08-admin-httponly-session-cookie.png)
- [ADMIN access](../../screenshots/epic-01/us-01-06/09-admin-role-authorized.png)
- [Access denied](../../screenshots/epic-01/us-01-06/10-admin-access-denied.png)
- [Verified identity](../../screenshots/epic-01/us-01-06/12-admin-verified-identity.png)
- [No browser call to the Gateway](../../screenshots/epic-01/us-01-06/13-admin-bff-no-gateway-call.png)
- [Gateway unavailable](../../screenshots/epic-01/us-01-06/14-admin-gateway-unreachable.png)
- [Automated tests](../../screenshots/epic-01/us-01-06/15-admin-session-tests.png)
- [Session expired](../../screenshots/epic-01/us-01-06/16-admin-session-expired.png)
- [Sign-out](../../screenshots/epic-01/us-01-06/17-admin-sign-out.png)
- [Container health](../../screenshots/epic-01/us-01-06/18-admin-container-healthy.png)
- [Verified identity from the container](../../screenshots/epic-01/us-01-06/19-admin-container-account.png)

All captures are in the
[screenshots directory](../../screenshots/epic-01/us-01-06/).

## 9. Limitations

- Sessions are stored in memory: restarting the server signs
  administrators out, and several instances would require shared storage.
- A stolen access token remains valid until it expires.
- Local URLs use HTTP. HTTPS is required outside local development.

# LogiFlow Admin

Next.js administration dashboard for the LogiFlow platform.

The application uses TypeScript, App Router and Tailwind CSS.
It follows the Backend For Frontend (BFF) architecture.

## 1. Prerequisites

- Node.js 24 LTS
- npm
- Next.js 16 (installed through npm)
- Tailwind CSS 4
- Inter typography through Fontsource
- Lucide icons through lucide-react
- IntelliJ IDEA with JavaScript, TypeScript, Node.js and Next.js support
- Microsoft Edge for local development

Verify the development environment:

```powershell
node --version
npm --version
```

## 2. Dependency Installation

From the repository root:

```powershell
cd admin

npm ci
```

## 3. IntelliJ IDEA Configuration

Open the LogiFlow monorepo in IntelliJ IDEA.

### Node.js Runtime

Navigate to:

File > Settings > Languages & Frameworks > JavaScript Runtime

Select the local Node.js 24 LTS installation and npm as
the package manager.

### Run Configuration

Navigate to:

Run > Edit Configurations > Add > npm

Configure:

| Parameter | Value |
|---|---|
| Name | LogiFlow Admin |
| package.json | admin/package.json |
| Command | run |
| Scripts | dev |
| Node runtime | Node.js 24 LTS |
| Package manager | npm |
| Arguments | None |

Paths are relative to the repository root.

Select LogiFlow Admin in the IntelliJ toolbar and
start the application.

## 4. Local Development

Alternatively, start the application from the terminal:

```powershell
cd admin

npm run dev
```

Application URL:

`http://localhost:6063`

The port must remain consistent with the Keycloak
redirect URIs configured for the administration client.

## 5. Infrastructure Endpoints

| Component | Local URL |
|---|---|
| Next.js Admin | http://localhost:6063 |
| Keycloak | http://localhost:6061 |
| API Gateway | http://localhost:6064 |

Keycloak realm: `smartdelivery`

OIDC client: `nextjs-admin`

These endpoints apply to development on the host machine.

Authentication and backend integration are implemented
progressively during US-01-06.

## 6. OpenID Connect Configuration

The administration application uses the confidential
Keycloak client `nextjs-admin` with Authorization Code
Flow and PKCE S256.

Copy `.env.example` to `.env.local` inside `admin/`.

`OIDC_CLIENT_SECRET` must match `NEXTJS_ADMIN_CLIENT_SECRET`
in the root `.env`: `keycloak-init` applies this value to
the Keycloak client.

Each secret can be generated with:

```powershell
node -e "console.log(require('node:crypto').randomBytes(32).toString('base64url'))"
```

Configure `OIDC_CLIENT_SECRET` and `OIDC_TRANSACTION_SECRET`
in `.env.local`.

Never commit this file.

Start Keycloak before running the administration
authentication flow.

### Authentication Endpoints

| Method | Path | Responsibility |
|---|---|---|
| POST | /api/auth/login | Initiate OIDC authentication |
| GET | /api/auth/callback/keycloak | Validate the authorization response and establish the session |
| GET | /api/auth/session | Retrieve current session status |
| POST | /api/auth/logout | End the local and Keycloak sessions |

### Server-side Session Management

After successful OIDC authentication, Next.js stores
the access token, refresh token and ID token exclusively
on the server.

The browser receives an opaque session identifier
through an HttpOnly cookie.

| Parameter | Value |
|---|---|
| Local cookie name | `logiflow-session` |
| HTTPS cookie name | `__Host-logiflow-session` |
| Session lifetime | 30 minutes |
| Cookie lifetime | 24 hours (opaque identifier only) |
| HttpOnly | true |
| SameSite | Lax |
| Secure | Enabled over HTTPS |
| Storage | In-memory Node.js session store |
| Maximum sessions | 1000 |

Access token expiration and session expiration are
managed independently.

Expired sessions are removed during session store
operations.

Sessions are invalidated when the server process
restarts. Multi-instance deployments require shared
server-side session storage.

The session endpoint returns authentication status
and session metadata without exposing OIDC tokens.

### Session Renewal and Sign-out

An expired access token is renewed on the server with the
refresh token, without extending the 30-minute session.
Concurrent requests share a single renewal. A 401 returned
by the API Gateway triggers one renewal and one retry.

Administrator authorization is verified again at each renewal.

Sign-out removes the local session, then ends the Keycloak
session from the server. The ID token is never placed in a
browser URL.

| Situation | Result |
|---|---|
| Session expired or ended in Keycloak | Sign-in page with an expiration message |
| Keycloak unavailable | Sign-in page with a service message |
| Sign-in cancelled or failed | Sign-in page with an error message |
| ADMIN role removed | Access denied |
| Keycloak unavailable during sign-out | Local session ended, warning displayed |

### Security

- Keep OIDC tokens exclusively on the server.
- Never expose tokens to browser JavaScript.
- Generate a new session identifier after authentication.
- Store only hashed session identifiers as session store keys.
- Disable caching of authentication endpoint responses.
- Allow HTTP only for local development.
- Require HTTPS outside the local development environment.

### Administrator Authorization

Access to the administration portal requires
a valid server-side session and the Keycloak
realm role ADMIN.

- Verify access token signatures using Keycloak JWKS.
- Extract realm roles from verified access tokens.
- Store authorized roles in the server-side session.
- Reject non-administrator accounts during the OIDC callback.
- Protect dashboard layouts and individual pages.
- Enforce authorization independently in BFF endpoints.
- Redirect unauthenticated users to the sign-in page.
- Redirect unauthorized users to the access-denied page.
- Redirect authenticated administrators to the dashboard.

### API Gateway Access

Business API requests are sent by the Next.js server
with the access token stored in the server-side session.

The browser never calls the API Gateway and never
receives the token.

Configure the Gateway address in `.env.local`:

```dotenv
API_GATEWAY_URL=http://localhost:6064
```

The account page calls `GET /api/me` and displays the
identity verified by the backend. Network, 401, 403 and
service errors are displayed without ending the session.

### Implementation Status

- ST-01-06-03: OIDC authentication and PKCE.
- ST-01-06-04: Server-side session management and HttpOnly cookies.
- ST-01-06-05: Administrator authorization and protected routes.
- ST-01-06-06: Server-side API Gateway access and `/api/me`.
- ST-01-06-07: Session renewal, sign-out and authentication errors.
- ST-01-06-08: Production container image and Docker Compose service.

## 7. Project Structure

| Directory | Responsibility |
|---|---|
| src/app/ | Pages, layouts and HTTP route handlers |
| src/components/ | Reusable UI components |
| src/features/ | Feature-specific logic and interfaces |
| src/lib/ | Shared configuration and server-side services |
| src/types/ | Shared TypeScript types |
| public/ | Static assets |
| tests/ | Application-specific tests |

Directories are introduced progressively as required.

## 8. Validation

```powershell
npm run lint

npm run typecheck

npm run build
```

To run the production build:

```powershell
npm run start
```

For test organization and execution, see the
[Testing Guide](tests/README.md).

### Docker

Define `NEXTJS_ADMIN_CLIENT_SECRET` and
`NEXTJS_ADMIN_TRANSACTION_SECRET` in the root `.env`, then run
from the repository root:

```powershell
docker compose up -d --build --wait admin api
```

The image contains no secrets: they are provided when the
container starts. The container uses port 6063, so stop it
before running `npm run dev`:

```powershell
docker compose stop admin
```

| Variable | Purpose |
|---|---|
| `ALLOW_LOCAL_HTTP` | Allows HTTP in production mode on localhost only |
| `OIDC_INTERNAL_URL` | Keycloak address used by the server inside Docker |

## 9. Development Guidelines

- Use TypeScript and Next.js App Router.
- Follow the Backend For Frontend architecture.
- Access business APIs through server-side BFF services.
- Never expose access or refresh tokens to browser JavaScript.
- Delegate authentication to Keycloak.
- Restrict administration features to authorized ADMIN users.
- Commit package-lock.json for reproducible dependencies.
- Never commit node_modules, generated build files,
  local IDE settings, credentials or tokens.
- Follow the shared [LogiFlow Design System](../docs/design.md).
- Use Inter as the application typeface.
- Use Lucide icons through lucide-react.
- Reuse centralized design tokens and shared UI components.
- Maintain visual consistency with the Flutter application.
# US-01-05 — Flutter Application & Authentication

## 1. Objective

Provide a single Flutter application for clients and drivers, with
Keycloak authentication, session management, role-based workspaces and
authenticated access to the backend through the API Gateway.

Implementation reference: `60a1373` (ST-01-05-07).

## 2. Architecture

| Component | Configuration |
|---|---|
| Flutter / Dart | 3.47.6 / 3.13.5 |
| OIDC library | `oidc` 5.0.2 |
| Web URL | `http://localhost:6062` |
| OIDC clients | `flutter-web` (Web), `flutter-mobile` (Android, iOS) |
| Runtime image | `nginxinc/nginx-unprivileged:1.30-alpine` |

```mermaid
flowchart LR
    B["Flutter Web (browser)"]
    N["Nginx :6062"]
    K["Keycloak :6061"]
    G["API Gateway :6064"]
    A["Backend API"]
    N -->|Static files| B
    B -->|OIDC + PKCE| K
    B -->|Bearer token| G
    G --> A
```

Nginx only serves the compiled application. The browser calls Keycloak
and the API Gateway directly.

Main source folders in `mobile/lib/`:

| Folder | Responsibility |
|---|---|
| `core/` | Configuration, theme, API client and workspace layout |
| `features/auth/` | OIDC, session, role guard and authentication screens |
| `features/account/` | Profile returned by `/api/me` |
| `features/client/`, `features/driver/` | Role-specific workspaces |

## 3. Authentication and Session

- Authorization Code Flow with PKCE S256. Credentials are entered only
  on the Keycloak login page, which uses the LogiFlow theme.
- The client and redirect URI are selected according to the platform.
  On the Web, Keycloak returns to `/redirect.html`.
- Tokens are kept in browser session storage on the Web and in
  platform secure storage on mobile.
- The session is restored after a page reload.
- Tokens are renewed with the refresh token. When Keycloak rejects the
  renewal, the local session is cleared and the login screen is displayed.
- Sign-out ends the Keycloak session and requests token revocation.

## 4. Role-Based Workspaces

| Realm role | Result |
|---|---|
| `CLIENT` | Client dashboard |
| `DRIVER` | Driver dashboard |
| `ADMIN`, no business role, or both `CLIENT` and `DRIVER` | Access denied |

`RoleGuard` reads the token only to select the interface. It is not a
security boundary: the Gateway and Backend API enforce authorization, as
described in [API Gateway & Backend Security](us-01-04-api-gateway-security.md).

## 5. API Access

`ApiClient` sends the access token as a Bearer credential to the Gateway.
The Account tab calls `GET /api/me` and displays the username and roles
verified by the backend.

| Situation | Behavior |
|---|---|
| Gateway unreachable, 10-second timeout or CORS rejection | Network error with retry |
| HTTP 401 | One token renewal and one retry, without leaving the screen |
| Renewal rejected by Keycloak | Return to the login screen |
| HTTP 403 | Access denied message |
| Other status or invalid response | Service unavailable message with retry |

An API failure does not sign the user out.

## 6. Containerization

The multi-stage `mobile/Dockerfile`:

1. Downloads the official Flutter SDK and verifies its SHA-256 checksum.
2. Runs the tests and builds Flutter Web.
3. Copies only the compiled files into a non-root Nginx image.

Nginx behavior:

| Request | Response |
|---|---|
| Unknown navigation path | `index.html` |
| `/redirect.html` | OIDC callback page, never cached |
| Missing file | HTTP 404 |

Access logs omit query strings because OIDC callbacks contain
authorization codes.

The image contains no secrets. The Gateway and Keycloak URLs are public
values compiled into the application: rebuild the image after changing them.

## 7. Execution

Run from the repository root. After creating a new Oracle volume,
initialize its schema first, as described in
[Oracle Integration](us-01-03-oracle-integration.md).

```powershell
docker compose up -d --build --wait flutter-web api
```

Open `http://localhost:6062` and sign in with `client1` or `driver1`.

Port 6062 is shared with `flutter run` and the `tests/oidc/` scripts.
Stop the container before using them:

```powershell
docker compose stop flutter-web
```

See the [mobile README](../../../mobile/README.md) for local development.

## 8. Validation

### Automated tests

```powershell
cd mobile
flutter analyze
flutter test
```

| Test file | Tests | Coverage |
|---|---:|---|
| `widget_test.dart` | 18 | Session, refresh, sign-out, roles, navigation, profile |
| `api_client_test.dart` | 10 | Bearer token, 401 retry, HTTP and network errors |
| `role_guard_test.dart` | 9 | Role resolution and malformed tokens |
| `profile_service_test.dart` | 2 | `/api/me` response parsing |
| **Total** | **39** | **39 passed** |

These tests use a simulated OIDC service and Gateway.

### Integration tests

`test/integration/authentication_flow_test.dart` runs the Flutter session
and API code against the real Keycloak, API Gateway and Backend API:

- PKCE login, `/api/me`, token refresh and sign-out, followed by the
  rejection of the old refresh token.
- Token renewal after an HTTP 401 returned by the Gateway.

Only the browser is replaced: the test submits the Keycloak login form
itself. The tests are skipped when the test password is not provided,
including during the Docker build.

From the repository root, with the infrastructure running:

```powershell
$env:KEYCLOAK_TEST_CLIENT_PASSWORD = ((Get-Content .env |
    Where-Object { $_ -match '^KEYCLOAK_TEST_CLIENT_PASSWORD=' }) -replace '^KEYCLOAK_TEST_CLIENT_PASSWORD=', '')

Push-Location mobile
try {
    flutter test test/integration
} finally {
    Pop-Location
    Remove-Item Env:KEYCLOAK_TEST_CLIENT_PASSWORD
}
```

Result: **2 passed**.

### Manual validation

| Scenario | Environment | Result |
|---|---|---|
| Keycloak login, session restoration and sign-out | `flutter run` | PASS |
| CLIENT and DRIVER workspaces, ADMIN denied | `flutter run` | PASS |
| `/api/me` profile for CLIENT and DRIVER | `flutter run` | PASS |
| Gateway unavailable | `flutter run` | PASS |
| Container health, navigation, callback and missing file | Docker | PASS |
| CLIENT login, `/api/me` profile, refresh and sign-out | Docker | PASS |

### Evidence

- [Keycloak login theme](../../screenshots/epic-01/us-01-05/04-keycloak-custom-login-theme.png)
- [Client dashboard](../../screenshots/epic-01/us-01-05/08-flutter-client-dashboard.png)
- [Driver dashboard](../../screenshots/epic-01/us-01-05/09-flutter-driver-dashboard.png)
- [ADMIN access denied](../../screenshots/epic-01/us-01-05/10-flutter-admin-access-denied.png)
- [Automated tests](../../screenshots/epic-01/us-01-05/11-flutter-api-tests.png)
- [Integration tests](../../screenshots/epic-01/us-01-05/18-flutter-integration-tests.png)
- [Gateway unavailable](../../screenshots/epic-01/us-01-05/14-flutter-gateway-unreachable.png)
- [Nginx routing](../../screenshots/epic-01/us-01-05/16-flutter-web-nginx-routing.png)
- [Profile from the container](../../screenshots/epic-01/us-01-05/17-flutter-web-container-profile.png)

All captures are in the
[screenshots directory](../../screenshots/epic-01/us-01-05/).

## 9. Limitations

- Native Android and iOS validation is deferred. Successful Web tests
  do not prove mobile compatibility.
- Browser session storage does not protect tokens against XSS.
- Local URLs use HTTP. HTTPS is required outside local development.
- Inter typography and Lucide icons remain to be aligned with the
  [Design System](../../design.md).

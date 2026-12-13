# OIDC and API Security Tests

This directory contains integration and end-to-end validation
scripts for LogiFlow authentication and authorization.

## Prerequisites

- Python 3
- Docker Desktop
- Docker Compose
- A configured local `.env` file
- Keycloak test users: client1, driver1 and admin1
- Local callback port 6062 available

Start the required services from the repository root:

```powershell
docker compose up -d --wait api api-gateway keycloak
```

## OIDC and PKCE validation

Run the authentication flow for each business role:

```powershell
python -B .\tests\oidc\test_pkce.py client1
python -B .\tests\oidc\test_pkce.py driver1
python -B .\tests\oidc\test_pkce.py admin1
```

An optional negative PKCE test is available:

```powershell
python -B .\tests\oidc\test_pkce.py client1 --negative
```

## End-to-end API security validation

```powershell
python -B .\tests\oidc\test_api_security.py
```

The script uses Authorization Code Flow with PKCE to obtain
real Keycloak access tokens.

Browser authentication is required for each test user.
The assertions and HTTP requests are automated.
Each Keycloak session is closed before testing the next user.

### Target services

| Service | URL |
|---------|-----|
| Backend API | http://localhost:6060 |
| API Gateway | http://localhost:6064 |
| Keycloak | http://localhost:6061 |

### Authorization matrix

| Endpoint | CLIENT | DRIVER | ADMIN |
|----------|--------|--------|-------|
| /api/me | 200 | 200 | 200 |
| /api/client/test | 200 | 403 | 403 |
| /api/driver/test | 403 | 200 | 403 |
| /api/admin/test | 403 | 403 | 200 |

Missing and invalid access tokens must return HTTP 401.

ID tokens must not be accepted as API access tokens.

### Coverage

- 8 missing-token checks
- 8 invalid-token checks
- 6 ID-token rejection checks
- 24 role-based authorization checks

Total: 46 HTTP checks.

The tests validate both direct backend access and access
through the API Gateway, demonstrating defense in depth.

They also verify standardized JSON security responses,
Bearer authentication challenges and authenticated identity.

### Expected result

```text
ALL TESTS PASSED: 46/46
```

## Security considerations

- Credentials must never be committed.
- Access tokens and refresh tokens must never be logged.
- Test credentials must remain in local environment configuration.
- Python cache files must not be committed.
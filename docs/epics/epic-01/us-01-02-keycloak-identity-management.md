# US-01-02 — Keycloak & Identity Management

## 1. Objective

Provide a centralized and reproducible identity management infrastructure for LogiFlow using Keycloak and OpenID Connect.

## 2. Infrastructure

| Component | Configuration |
|---|---|
| Keycloak | 26.8.2 |
| PostgreSQL | 17.12 |
| Realm | `smartdelivery` |
| Docker network | `sda-net` |
| Persistent volume | `keycloak-data` |
| Public URL | `http://localhost:6061` |
| Internal URL | `http://keycloak:6061` |

PostgreSQL is dedicated to Keycloak. Oracle remains the business database.

## 3. Configuration and Startup

The versioned realm configuration is located at:

`infra/keycloak/realms/smartdelivery-realm.json`

Create a local `.env` from `.env.example` if it does not already exist. Configure the Keycloak administrator, database and test user passwords.

Test user passwords must contain 64 lowercase hexadecimal characters.

From the repository root:

```powershell
docker compose up -d --wait
docker compose run --rm keycloak-init
```

Keycloak imports the realm automatically on initial startup.

The synchronization service imports missing resources and initializes missing test user passwords without overwriting existing resources.

Run it after pulling realm configuration changes.

See `infra/keycloak/scripts/README.md` for synchronization details.

## 4. Roles and Test Accounts

| Username | Realm role | Password variable |
|---|---|---|
| `client1` | `CLIENT` | `KEYCLOAK_TEST_CLIENT_PASSWORD` |
| `driver1` | `DRIVER` | `KEYCLOAK_TEST_DRIVER_PASSWORD` |
| `admin1` | `ADMIN` | `KEYCLOAK_TEST_ADMIN_PASSWORD` |

Business roles are independent, non-composite realm roles. No business role is assigned automatically.

The technical Keycloak administrator is separate from the business `ADMIN` role.

Test accounts are intended for local development only. Access to the Keycloak Account Console is not required.

## 5. OIDC Integration

All application clients are configured for Authorization Code Flow with PKCE S256.

Implicit Flow, Direct Access Grants and Service Accounts are disabled.

| Client ID | Type |
|---|---|
| `flutter-mobile` | Public |
| `flutter-web` | Public |
| `nextjs-admin` | Confidential |

### Redirect URIs

| Client | Redirect URI |
|---|---|
| Mobile | `com.logiflow.mobile:/oauth2redirect` |
| Web | `http://localhost:6062/auth/callback` |
| Admin | `http://localhost:6063/api/auth/callback/keycloak` |

### Logout Redirect URIs

| Client | Redirect URI |
|---|---|
| Mobile | `com.logiflow.mobile:/logout` |
| Web | `http://localhost:6062/` |
| Admin | `http://localhost:6063/` |

Flutter Web allows the origin `http://localhost:6062`.

The Next.js client secret is defined by `NEXTJS_ADMIN_CLIENT_SECRET` in the root `.env`, applied by `keycloak-init`, and must be stored exclusively in server-side environment variables.

## 6. Backend Integration

### Issuer

```
http://localhost:6061/realms/smartdelivery
```

### OIDC Discovery

```
http://localhost:6061/realms/smartdelivery/.well-known/openid-configuration
```

### Internal JWKS Endpoint

```
http://keycloak:6061/realms/smartdelivery/protocol/openid-connect/certs
```

Use the public issuer for JWT issuer validation and the internal JWKS endpoint for retrieving public signing keys from Docker.

The dynamic backchannel configuration avoids host machine DNS changes.

### Spring Security Configuration

For US-01-04:

```properties
spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost:6061/realms/smartdelivery
spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://keycloak:6061/realms/smartdelivery/protocol/openid-connect/certs
```

These properties must be complemented by audience validation and realm role conversion.

### JWT Claims

| Claim | Purpose |
|---|---|
| `sub` | User identifier within the realm |
| `preferred_username` | Username |
| `iss` | Token issuer |
| `azp` | Authorized client |
| `exp` | Expiration |
| `realm_access.roles` | Business roles |

Map `CLIENT`, `DRIVER` and `ADMIN` to Spring Security authorities `ROLE_CLIENT`, `ROLE_DRIVER` and `ROLE_ADMIN`.

Access token lifetime: 300 seconds.

## 7. Validation

Run the interactive OIDC integration tests using Python:

```powershell
python tests/oidc/test_pkce.py client1 --negative
python tests/oidc/test_pkce.py driver1
python tests/oidc/test_pkce.py admin1
```

Port 6062 must be available.

Validated scenarios:

- OIDC discovery and JWKS accessibility.
- Authentication of all three business roles through `flutter-web`.
- Authorization Code + PKCE.
- Rejection of an incorrect PKCE verifier.
- JWT identity and role claims.
- Token renewal and logout.
- Refresh token rejection after logout.
- Idempotent synchronization.
- Realm roles and OIDC client persistence.

All three OIDC integration tests passed.

The integration script inspects JWT claims without cryptographic signature verification.

## 8. Reproducibility and Security

The versioned realm JSON defines the realm, roles, OIDC clients and test users without embedding credentials.

The synchronization script initializes missing passwords from local environment variables.

The startup commands described in Section 3 are intended to provision a clean development environment.

Synchronization is additive: existing resources are neither overwritten nor deleted.

Never commit `.env`, passwords, client secrets, authorization codes, raw tokens or sensitive realm exports.

Never remove the persistent volume during normal synchronization.

## 9. Remaining Integration Work

- Configure the backend access token audience and cryptographic JWT validation in US-01-04.
- Integrate native mobile and web authentication in US-01-05.
- Integrate confidential OIDC authentication and server-side sessions in US-01-06.
- Adapt the public Keycloak URL for physical mobile devices and production HTTPS.

## 10. Validation Evidence

- [Healthy infrastructure](../../screenshots/epic-01/us-01-02/01-containers-healthy.png)
- [Realm configuration](../../screenshots/epic-01/us-01-02/04-smartdelivery-realm.png)
- [OIDC clients](../../screenshots/epic-01/us-01-02/08-oidc-clients.png)
- [User role validation](../../screenshots/epic-01/us-01-02/11-users-roles-validation.png)
- [PKCE and JWT tests](../../screenshots/epic-01/us-01-02/13-pkce-jwt-validation.png)

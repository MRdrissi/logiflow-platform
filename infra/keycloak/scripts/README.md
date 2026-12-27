# Keycloak Synchronization

## Purpose

Synchronize the Keycloak realm with the versioned configuration
while preserving existing data and credentials.

## Startup

Start the complete infrastructure:

```powershell
docker compose up -d
```

Or start only the identity infrastructure:

```powershell
docker compose up -d keycloak-init
docker compose wait keycloak-init
```

Synchronization runs automatically once Keycloak is healthy.

## Synchronization

After pulling Keycloak configuration or script changes:

```powershell
docker compose up -d keycloak-init
docker compose wait keycloak-init
```

An explicit Compose restart of Keycloak also restarts
the existing initialization container:

```powershell
docker compose restart keycloak
```

Direct container restarts outside Compose do not trigger
automatic synchronization.

## Behavior

- Imports missing realm resources using `SKIP`.
- Updates the login theme and Flutter Web redirect URIs.
- Sends emails to the local Mailpit mailbox.
- Gives the `driver-service` service account the `manage-users` role only,
  and its client the `kc-admin-api` scope required since Keycloak 26.8.2.
- Initializes missing test user passwords.
- Preserves existing credentials and persistent data.
- Exits after synchronization without restarting continuously.

The script is idempotent. Updates to existing resources
must be explicitly implemented.

## Test Users

| Username | Realm role |
|---|---|
| `client1` | `CLIENT` |
| `client2` | `CLIENT` |
| `driver1` | `DRIVER` |
| `admin1` | `ADMIN` |

Required `.env` variables:

- `KEYCLOAK_TEST_CLIENT_PASSWORD`
- `KEYCLOAK_TEST_DRIVER_PASSWORD`
- `KEYCLOAK_TEST_ADMIN_PASSWORD`

- `DRIVER_SERVICE_CLIENT_SECRET`: at least 32 characters among
  letters, digits, `_` and `-`

Optional `.env` variable:

- `KEYCLOAK_TEST_CLIENT2_PASSWORD`: without it, `client2` exists
  but cannot sign in. It is only used by the
  [admin integration test](../../../tests/admin/README.md).

Passwords must contain 64 lowercase hexadecimal characters.
Never commit credentials or tokens.

## Verification

```powershell
docker compose logs keycloak-init
docker compose ps -a keycloak-init
```

Expected: `Realm synchronization completed successfully.`
and container status `Exited (0)`.
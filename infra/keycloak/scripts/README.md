# Keycloak Synchronization

## Purpose

The `sync-realm.sh` script synchronizes missing resources from
`../realms/smartdelivery-realm.json` into the existing Keycloak realm.

## Usage

Run the following commands from the repository root:

```powershell
docker compose up -d --wait
docker compose run --rm keycloak-init
```

Run the synchronization after pulling changes affecting the realm configuration.

## Behavior

- Waits for Keycloak to become healthy.
- Uses administrator credentials from `.env`.
- Imports missing realm resources.
- Skips existing resources to avoid duplicates.
- Preserves PostgreSQL data.
- Removes the temporary container after execution.

## Test Users

The synchronization provisions three development accounts:

| Username | Realm role |
|---|---|
| `client1` | `CLIENT` |
| `driver1` | `DRIVER` |
| `admin1` | `ADMIN` |

Configure the following variables in the local `.env` file:

- `KEYCLOAK_TEST_CLIENT_PASSWORD`
- `KEYCLOAK_TEST_DRIVER_PASSWORD`
- `KEYCLOAK_TEST_ADMIN_PASSWORD`

Passwords must contain 64 lowercase hexadecimal characters.

Missing passwords are initialized automatically. Existing passwords
are preserved during subsequent synchronizations.

These accounts are intended for local development and testing only.
Never commit passwords or tokens.

## Limitations

Synchronization is additive (`SKIP` strategy).
Existing resources are neither updated nor deleted.

The script can be executed repeatedly without duplicating resources.
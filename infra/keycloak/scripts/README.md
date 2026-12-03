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

## Limitations

Synchronization is additive (`SKIP` strategy).
Existing resources are neither updated nor deleted.

The script can be executed repeatedly without duplicating resources.
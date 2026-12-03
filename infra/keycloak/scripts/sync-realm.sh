#!/usr/bin/env bash

set -euo pipefail

KCADM=/opt/keycloak/bin/kcadm.sh
REALM=smartdelivery
REALM_FILE=/opt/keycloak/realms/smartdelivery-realm.json

echo "Synchronizing realm: ${REALM}"

"$KCADM" create partialImport \
    --no-config \
    --server "$KEYCLOAK_INTERNAL_URL" \
    --realm master \
    --user "$KEYCLOAK_ADMIN_USERNAME" \
    -r "$REALM" \
    -s ifResourceExists=SKIP \
    -f "$REALM_FILE"

echo "Realm synchronization completed successfully."

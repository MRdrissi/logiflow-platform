#!/usr/bin/env bash

set -euo pipefail

KCADM=/opt/keycloak/bin/kcadm.sh
REALM=smartdelivery
REALM_FILE=/opt/keycloak/realms/smartdelivery-realm.json

# Validate local test credentials.
for name in \
    KEYCLOAK_TEST_CLIENT_PASSWORD \
    KEYCLOAK_TEST_DRIVER_PASSWORD \
    KEYCLOAK_TEST_ADMIN_PASSWORD
do
    if [[ ! "${!name:-}" =~ ^[a-f0-9]{64}$ ]]; then
        echo "Missing or invalid variable: ${name}" >&2
        exit 1
    fi
done

umask 077
CONFIG_DIR=$(mktemp -d)
CONFIG_FILE="${CONFIG_DIR}/kcadm.config"

trap 'rm -rf "$CONFIG_DIR"' EXIT

echo "Authenticating to Keycloak"

"$KCADM" config credentials \
    --server "$KEYCLOAK_INTERNAL_URL" \
    --realm master \
    --user "$KEYCLOAK_ADMIN_USERNAME" \
    --config "$CONFIG_FILE"

echo "Synchronizing realm: ${REALM}"

"$KCADM" create partialImport \
    -r "$REALM" \
    -s ifResourceExists=SKIP \
    -f "$REALM_FILE" \
    --config "$CONFIG_FILE"

initialize_password() {
    local username="$1"
    local password="$2"
    local user_id
    local credential_types

    user_id=$("$KCADM" get users \
        -r "$REALM" \
        -q "username=${username}" \
        -q exact=true \
        --fields id \
        --format csv \
        --noquotes \
        --config "$CONFIG_FILE")

    if [[ -z "$user_id" || "$user_id" == *$'\n'* ]]; then
        echo "Unable to identify user: ${username}" >&2
        return 1
    fi

    credential_types=$("$KCADM" get "users/${user_id}/credentials" \
        -r "$REALM" \
        --fields type \
        --format csv \
        --noquotes \
        --config "$CONFIG_FILE")

    if grep -qx password <<< "$credential_types"; then
        echo "Password already configured: ${username}"
        return 0
    fi

    printf '{"type":"password","value":"%s","temporary":false}\n' \
        "$password" |
        "$KCADM" update "users/${user_id}/reset-password" \
            -r "$REALM" \
            -n \
            -f - \
            --config "$CONFIG_FILE"

    echo "Password initialized: ${username}"
}

initialize_password client1 "$KEYCLOAK_TEST_CLIENT_PASSWORD"
initialize_password driver1 "$KEYCLOAK_TEST_DRIVER_PASSWORD"
initialize_password admin1 "$KEYCLOAK_TEST_ADMIN_PASSWORD"

echo "Realm synchronization completed successfully."
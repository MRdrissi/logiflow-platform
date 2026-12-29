#!/usr/bin/env bash

set -euo pipefail

KCADM=/opt/keycloak/bin/kcadm.sh
REALM=smartdelivery
REALM_FILE=/opt/keycloak/realms/smartdelivery-realm.json
AUDIENCE_SCOPE=logiflow-api-audience
AUDIENCE_SCOPE_FILE=/opt/keycloak/scripts/logiflow-api-audience.json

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

# client2 is only used by the admin integration test: its password is optional.
if [[ ! "${KEYCLOAK_TEST_CLIENT2_PASSWORD:-}" =~ ^([a-f0-9]{64})?$ ]]; then
    echo "Invalid variable: KEYCLOAK_TEST_CLIENT2_PASSWORD" >&2
    exit 1
fi

if [[ ! "${NEXTJS_ADMIN_CLIENT_SECRET:-}" =~ ^[A-Za-z0-9_-]{32,}$ ]]; then
    echo "Missing or invalid variable: NEXTJS_ADMIN_CLIENT_SECRET" >&2
    exit 1
fi

if [[ ! "${DRIVER_SERVICE_CLIENT_SECRET:-}" =~ ^[A-Za-z0-9_-]{32,}$ ]]; then
    echo "Missing or invalid variable: DRIVER_SERVICE_CLIENT_SECRET" >&2
    exit 1
fi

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

echo "Configuring LogiFlow login theme"

"$KCADM" update "realms/${REALM}" \
    -s displayName=LogiFlow \
    -s loginTheme=logiflow \
    --config "$CONFIG_FILE"

echo "Configuring invitation emails"

# Local mailbox only: Mailpit never forwards the messages.
"$KCADM" update "realms/${REALM}" \
    -s 'smtpServer={"host":"mailpit","port":"1025","from":"no-reply@logiflow.test","fromDisplayName":"LogiFlow","auth":"false","ssl":"false","starttls":"false"}' \
    --config "$CONFIG_FILE"

echo "Synchronizing Flutter Web redirect URIs"

FLUTTER_WEB_ID=$("$KCADM" get clients \
    -r "$REALM" \
    -q clientId=flutter-web \
    --fields id \
    --format csv \
    --noquotes \
    --config "$CONFIG_FILE")

if [[ -z "$FLUTTER_WEB_ID" || "$FLUTTER_WEB_ID" == *$'\n'* ]]; then
    echo "Unable to identify flutter-web client" >&2
    exit 1
fi

"$KCADM" update "clients/${FLUTTER_WEB_ID}" \
    -r "$REALM" \
    -s 'redirectUris=["http://localhost:6062/auth/callback","http://localhost:6062/redirect.html"]' \
    -s 'attributes."post.logout.redirect.uris"=http://localhost:6062/##http://localhost:6062/redirect.html' \
    --config "$CONFIG_FILE"

echo "Synchronizing Next.js admin client secret"

NEXTJS_ADMIN_ID=$("$KCADM" get clients \
    -r "$REALM" \
    -q clientId=nextjs-admin \
    --fields id \
    --format csv \
    --noquotes \
    --config "$CONFIG_FILE")

if [[ -z "$NEXTJS_ADMIN_ID" || "$NEXTJS_ADMIN_ID" == *$'\n'* ]]; then
    echo "Unable to identify nextjs-admin client" >&2
    exit 1
fi

# The secret is sent through stdin to keep it out of the process arguments.
printf '{"secret":"%s"}\n' "$NEXTJS_ADMIN_CLIENT_SECRET" |
    "$KCADM" update "clients/${NEXTJS_ADMIN_ID}" \
        -r "$REALM" \
        -m \
        -f - \
        --config "$CONFIG_FILE"

echo "Synchronizing driver-service service account"

DRIVER_SERVICE_ID=$("$KCADM" get clients \
    -r "$REALM" \
    -q clientId=driver-service \
    --fields id \
    --format csv \
    --noquotes \
    --config "$CONFIG_FILE")

if [[ -z "$DRIVER_SERVICE_ID" || "$DRIVER_SERVICE_ID" == *$'\n'* ]]; then
    echo "Unable to identify driver-service client" >&2
    exit 1
fi

printf '{"secret":"%s"}\n' "$DRIVER_SERVICE_CLIENT_SECRET" |
    "$KCADM" update "clients/${DRIVER_SERVICE_ID}" \
        -r "$REALM" \
        -m \
        -f - \
        --config "$CONFIG_FILE"

DRIVER_SERVICE_ACCOUNT_ID=$("$KCADM" get \
    "clients/${DRIVER_SERVICE_ID}/service-account-user" \
    -r "$REALM" \
    --fields id \
    --format csv \
    --noquotes \
    --config "$CONFIG_FILE")

if [[ -z "$DRIVER_SERVICE_ACCOUNT_ID" || "$DRIVER_SERVICE_ACCOUNT_ID" == *$'\n'* ]]; then
    echo "Unable to identify driver-service service account" >&2
    exit 1
fi

# manage-users only: no access to the realm or client configuration.
"$KCADM" add-roles \
    -r "$REALM" \
    --uid "$DRIVER_SERVICE_ACCOUNT_ID" \
    --cclientid realm-management \
    --rolename manage-users \
    --config "$CONFIG_FILE"

# Synchronize the shared API audience client scope.
echo "Synchronizing API audience client scope"

find_client_scope() {
    local expected="$1"
    local scopes
    local id
    local name

    scopes=$("$KCADM" get client-scopes \
        -r "$REALM" \
        --fields id,name \
        --format csv \
        --noquotes \
        --config "$CONFIG_FILE") || return 1

    while IFS=, read -r id name; do
        if [[ "$name" == "$expected" ]]; then
            printf '%s\n' "$id"
        fi
    done <<< "$scopes"

    return 0
}

scope_id=$(find_client_scope "$AUDIENCE_SCOPE")

if [[ -z "$scope_id" ]]; then
    "$KCADM" create client-scopes \
        -r "$REALM" \
        -f "$AUDIENCE_SCOPE_FILE" \
        --config "$CONFIG_FILE"

    scope_id=$(find_client_scope "$AUDIENCE_SCOPE")

    echo "Client scope created: ${AUDIENCE_SCOPE}"
else
    echo "Client scope already exists: ${AUDIENCE_SCOPE}"
fi

if [[ -z "$scope_id" || "$scope_id" == *$'\n'* ]]; then
    echo "Unable to identify audience client scope" >&2
    exit 1
fi

# Assign the API audience scope to authorized frontend clients.
for client in flutter-mobile flutter-web nextjs-admin
do
    client_id=$("$KCADM" get clients \
        -r "$REALM" \
        -q "clientId=${client}" \
        --fields id \
        --format csv \
        --noquotes \
        --config "$CONFIG_FILE")

    if [[ -z "$client_id" || "$client_id" == *$'\n'* ]]; then
        echo "Unable to identify client: ${client}" >&2
        exit 1
    fi

    "$KCADM" update \
        "clients/${client_id}/default-client-scopes/${scope_id}" \
        -r "$REALM" \
        -n \
        --config "$CONFIG_FILE"

    echo "Audience scope assigned to: ${client}"
done

# Keycloak 26.8.2 refuses Admin API tokens without this built-in scope.
admin_api_scope_id=$(find_client_scope kc-admin-api)

if [[ -z "$admin_api_scope_id" || "$admin_api_scope_id" == *$'\n'* ]]; then
    echo "Unable to identify kc-admin-api client scope" >&2
    exit 1
fi

"$KCADM" update \
    "clients/${DRIVER_SERVICE_ID}/default-client-scopes/${admin_api_scope_id}" \
    -r "$REALM" \
    -n \
    --config "$CONFIG_FILE"

echo "Admin API scope assigned to: driver-service"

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

if [[ -n "${KEYCLOAK_TEST_CLIENT2_PASSWORD:-}" ]]; then
    initialize_password client2 "$KEYCLOAK_TEST_CLIENT2_PASSWORD"
else
    echo "Password not configured: client2 (KEYCLOAK_TEST_CLIENT2_PASSWORD is empty)"
fi

echo "Realm synchronization completed successfully."

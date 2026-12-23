import "server-only";

import * as oidc from "openid-client";

import {
    getAuthConfig,
    toServerUrl,
} from "@/lib/config/auth-config";

import {
    verifyAccessTokenRoles,
} from "@/lib/auth/access-token";

import {
    getOidcClient,
} from "@/lib/auth/oidc-client";

import {
    hasAdminRole,
} from "@/lib/auth/role-guard";

import {
    RenewalRejectedError,
    type Session,
    type SessionTokens,
} from "@/lib/auth/session-store";

const LOGOUT_TIMEOUT_MS = 10_000;

export async function exchangeRefreshToken(
    session: Session
): Promise<SessionTokens> {
    const client = await getOidcClient();

    const tokens = await requestTokens(
        client,
        session.refreshToken ?? ""
    );

    if (typeof tokens.expires_in !== "number") {
        throw new Error("Invalid token response");
    }

    const roles = await verifyAccessTokenRoles(
        tokens.access_token,
        session.subject,
        client
    );

    if (!hasAdminRole(roles)) {
        throw new RenewalRejectedError("forbidden");
    }

    return {
        roles,
        accessToken: tokens.access_token,
        refreshToken:
            tokens.refresh_token ?? session.refreshToken,
        idToken: tokens.id_token ?? session.idToken,
        expiresIn: tokens.expires_in,
    };
}

async function requestTokens(
    client: oidc.Configuration,
    refreshToken: string
) {
    try {
        return await oidc.refreshTokenGrant(
            client,
            refreshToken
        );

    } catch (error) {
        if (
            error instanceof oidc.ResponseBodyError &&
            error.error === "invalid_grant"
        ) {
            throw new RenewalRejectedError("expired");
        }

        throw error;
    }
}

/**
 * Ends the Keycloak session from the server.
 *
 * The standard browser redirect would expose the ID token in its URL.
 */
export async function endKeycloakSession(
    refreshToken: string
): Promise<void> {
    const auth = getAuthConfig();
    const client = await getOidcClient();
    const endpoint =
        client.serverMetadata().end_session_endpoint;

    if (!endpoint) {
        throw new Error("Missing Keycloak logout endpoint");
    }

    const response = await fetch(toServerUrl(endpoint, auth), {
        method: "POST",
        body: new URLSearchParams({
            client_id: auth.clientId,
            client_secret: auth.clientSecret,
            refresh_token: refreshToken,
        }),
        cache: "no-store",
        redirect: "manual",
        signal: AbortSignal.timeout(LOGOUT_TIMEOUT_MS),
    });

    if (response.ok) {
        return;
    }

    const body: unknown = await response.json()
        .catch(() => null);

    // The Keycloak session has already ended.
    if (
        typeof body === "object" &&
        body !== null &&
        "error" in body &&
        body.error === "invalid_grant"
    ) {
        return;
    }

    throw new Error("Keycloak logout failed");
}

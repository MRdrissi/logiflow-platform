import "server-only";

import {
    createRemoteJWKSet,
    jwtVerify,
} from "jose";

import type {
    Configuration,
} from "openid-client";

import {
    getAuthConfig,
    toServerUrl,
} from "@/lib/config/auth-config";

import {
    extractRealmRoles,
} from "@/lib/auth/role-guard";

export async function verifyAccessTokenRoles(
    accessToken: string,
    subject: string,
    client: Configuration
): Promise<string[]> {
    const auth = getAuthConfig();

    const jwksUri = client.serverMetadata().jwks_uri;

    if (!jwksUri) {
        throw new Error("Missing Keycloak JWKS URI");
    }

    const jwks = createRemoteJWKSet(
        new URL(toServerUrl(jwksUri, auth))
    );

    const { payload } = await jwtVerify(
        accessToken,
        jwks,
        {
            issuer: auth.issuer.href,
            subject,
            algorithms: ["RS256"],
            requiredClaims: ["exp", "iat", "sub", "azp"],
        }
    );

    if (
        payload.azp !== auth.clientId ||
        payload.typ !== "Bearer"
    ) {
        throw new Error("Invalid access token");
    }

    return extractRealmRoles(payload);
}
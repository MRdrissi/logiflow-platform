import { NextRequest, NextResponse } from "next/server";
import * as oidc from "openid-client";

import {
    getAuthConfig,
} from "@/lib/config/auth-config";

import {
    authErrorPath,
    type AuthErrorCode,
} from "@/lib/auth/auth-error";

import {
    getOidcClient,
} from "@/lib/auth/oidc-client";

import {
    transactionCookieName,
    decryptTransaction,
    clearTransactionCookie,
} from "@/lib/auth/oidc-transaction";

import {
    createSession,
    deleteSession,
} from "@/lib/auth/session-store";

import {
    sessionCookieName,
    setSessionCookie,
    clearSessionCookie,
} from "@/lib/auth/session-cookie";

import {
    verifyAccessTokenRoles,
} from "@/lib/auth/access-token";

import {
    hasAdminRole,
} from "@/lib/auth/role-guard";

function callbackError(
    code: AuthErrorCode,
    appUrl: URL
) {
    const response = NextResponse.redirect(
        new URL(authErrorPath(code), appUrl),
        303
    );

    response.headers.set("Cache-Control", "no-store");
    response.headers.set("Referrer-Policy", "no-referrer");

    clearTransactionCookie(response);

    return response;
}

export async function GET(request: NextRequest) {
    let auth: ReturnType<typeof getAuthConfig>;

    try {
        auth = getAuthConfig();

    } catch {
        return NextResponse.json(
            { error: "Authentication configuration unavailable" },
            {
                status: 500,
                headers: { "Cache-Control": "no-store" },
            }
        );
    }

    try {
        const cookie = request.cookies.get(
            transactionCookieName()
        );

        if (!cookie?.value) {
            return callbackError(
                "sign-in-failed",
                auth.appUrl
            );
        }

        const transaction = await decryptTransaction(
            cookie.value
        );

        const client = await getOidcClient();

        const callbackUrl = new URL(auth.redirectUri);

        callbackUrl.search = request.nextUrl.search;

        const tokens = await oidc.authorizationCodeGrant(
            client,
            callbackUrl,
            {
                pkceCodeVerifier: transaction.codeVerifier,
                expectedState: transaction.state,
                expectedNonce: transaction.nonce,
                idTokenExpected: true,
            }
        );

        const claims = tokens.claims();

        if (
            !claims?.sub ||
            !tokens.access_token ||
            !tokens.id_token ||
            typeof tokens.expires_in !== "number" ||
            !Number.isFinite(tokens.expires_in) ||
            tokens.expires_in <= 0
        ) {
            throw new Error("Invalid token response");
        }

        const username =
            typeof claims.preferred_username === "string"
                ? claims.preferred_username
                : claims.sub;

        const previousSessionId = request.cookies.get(
            sessionCookieName()
        )?.value;

        const roles = await verifyAccessTokenRoles(
            tokens.access_token,
            claims.sub,
            client
        );

        if (!hasAdminRole(roles)) {
            deleteSession(previousSessionId);

            const response = NextResponse.redirect(
                new URL("/access-denied", auth.appUrl),
                303
            );

            response.headers.set(
                "Cache-Control",
                "no-store"
            );

            response.headers.set(
                "Referrer-Policy",
                "no-referrer"
            );

            clearTransactionCookie(response);
            clearSessionCookie(response);

            return response;
        }

        // Prepare the successful authentication response.

        const response = NextResponse.redirect(
            new URL("/dashboard", auth.appUrl),
            303
        );

        response.headers.set(
            "Cache-Control",
            "no-store"
        );

        response.headers.set(
            "Referrer-Policy",
            "no-referrer"
        );

        // Create a new server-side session.

        const sessionId = createSession({
            subject: claims.sub,
            username,
            roles,

            accessToken: tokens.access_token,

            refreshToken:
                tokens.refresh_token ?? null,

            idToken: tokens.id_token,

            expiresIn: tokens.expires_in,
        });

        // Replace the previous session.

        deleteSession(previousSessionId);

        // Remove the temporary OIDC transaction.

        clearTransactionCookie(response);

        // Issue the browser session cookie.

        setSessionCookie(response, sessionId);

        return response;

    } catch {
        console.error("OIDC authentication or session creation failed");

        return callbackError(
            "sign-in-failed",
            auth.appUrl
        );
    }
}
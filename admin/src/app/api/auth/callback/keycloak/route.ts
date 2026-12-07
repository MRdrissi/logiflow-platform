import { NextRequest, NextResponse } from "next/server";
import * as oidc from "openid-client";

import {
    getAuthConfig,
} from "@/lib/config/auth-config";

import {
    getOidcClient,
} from "@/lib/auth/oidc-client";

import {
    transactionCookieName,
    decryptTransaction,
    clearTransactionCookie,
} from "@/lib/auth/oidc-transaction";

function callbackResponse(
    body: Record<string, unknown>,
    status: number
) {
    const response = NextResponse.json(body, {
        status,
        headers: {
            "Cache-Control": "no-store",
            "Referrer-Policy": "no-referrer",
        },
    });

    clearTransactionCookie(response);

    return response;
}

export async function GET(request: NextRequest) {
    try {
        getAuthConfig();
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
            return callbackResponse(
                { error: "Missing OIDC transaction" },
                400
            );
        }

        const transaction = await decryptTransaction(
            cookie.value
        );

        const auth = getAuthConfig();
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

        if (!claims?.sub) {
            throw new Error("Invalid user identity");
        }

        // ST-01-06-04:
        // Persist tokens in the server-side session store.

        return callbackResponse(
            {
                authentication: "SUCCESS",
                oidcValidated: true,
                accessTokenReceived: Boolean(tokens.access_token),
                idTokenReceived: Boolean(tokens.id_token),
                refreshTokenReceived: Boolean(tokens.refresh_token),
                sessionEstablished: false,
            },
            200
        );

    } catch {
        console.error("OIDC callback validation failed");

        return callbackResponse(
            { error: "OIDC authentication failed" },
            400
        );
    }
}
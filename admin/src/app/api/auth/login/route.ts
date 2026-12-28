import { NextRequest, NextResponse } from "next/server";
import * as oidc from "openid-client";

import {
    getAuthConfig,
} from "@/lib/config/auth-config";

import {
    authErrorPath,
} from "@/lib/auth/auth-error";

import {
    getOidcClient,
} from "@/lib/auth/oidc-client";

import {
    encryptTransaction,
    setTransactionCookie,
} from "@/lib/auth/oidc-transaction";

export async function POST(request: NextRequest) {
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
        if (request.headers.get("origin") !== auth.appUrl.origin) {
            return NextResponse.json(
                { error: "Invalid request origin" },
                {
                    status: 403,
                    headers: { "Cache-Control": "no-store" },
                }
            );
        }

        const client = await getOidcClient();

        const state = oidc.randomState();
        const nonce = oidc.randomNonce();
        const codeVerifier = oidc.randomPKCECodeVerifier();

        const codeChallenge =
            await oidc.calculatePKCECodeChallenge(
                codeVerifier
            );

        const authorizationUrl = oidc.buildAuthorizationUrl(
            client,
            {
                response_type: "code",
                response_mode: "query",
                redirect_uri: auth.redirectUri,
                scope: "openid profile email",

                state,
                nonce,

                code_challenge: codeChallenge,
                code_challenge_method: "S256",
            }
        );

        // Force reauthentication when returning from access denied.
        // Preserve the default SSO behavior for regular sign-ins.
        if (request.nextUrl.searchParams.get("switchAccount") === "1") {
            authorizationUrl.searchParams.set("prompt", "login");
        }

        const transaction = await encryptTransaction({
            state,
            nonce,
            codeVerifier,
        });

        const response = NextResponse.redirect(
            authorizationUrl,
            303
        );

        response.headers.set("Cache-Control", "no-store");

        setTransactionCookie(response, transaction);

        return response;

    } catch {
        console.error("Unable to initiate OIDC authentication");

        const response = NextResponse.redirect(
            new URL(
                authErrorPath("service-unavailable"),
                auth.appUrl
            ),
            303
        );

        response.headers.set("Cache-Control", "no-store");

        return response;
    }
}
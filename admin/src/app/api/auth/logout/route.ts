import { NextRequest, NextResponse } from "next/server";

import {
    getAuthConfig,
} from "@/lib/config/auth-config";

import {
    authErrorPath,
} from "@/lib/auth/auth-error";

import {
    endKeycloakSession,
} from "@/lib/auth/session-renewal";

import {
    deleteSession,
    getSession,
} from "@/lib/auth/session-store";

import {
    clearSessionCookie,
    sessionCookieName,
} from "@/lib/auth/session-cookie";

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

    if (request.headers.get("origin") !== auth.appUrl.origin) {
        return NextResponse.json(
            { error: "Invalid request origin" },
            {
                status: 403,
                headers: { "Cache-Control": "no-store" },
            }
        );
    }

    const sessionId = request.cookies.get(
        sessionCookieName()
    )?.value;

    const session = getSession(sessionId);

    // The local session always ends, even if Keycloak is unavailable.
    deleteSession(sessionId);

    let path = "/";

    if (session?.refreshToken) {
        try {
            await endKeycloakSession(session.refreshToken);

        } catch {
            console.error("Unable to end the Keycloak session");

            path = authErrorPath("logout-incomplete");
        }
    }

    const response = NextResponse.redirect(
        new URL(path, auth.appUrl),
        303
    );

    response.headers.set("Cache-Control", "no-store");

    clearSessionCookie(response);

    return response;
}

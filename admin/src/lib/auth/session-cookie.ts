import "server-only";

import type { NextResponse } from "next/server";

import { getAuthConfig } from "@/lib/config/auth-config";

// The cookie outlives the server-side session, so that an expired session
// can be reported to the user. It only holds an opaque identifier.
const COOKIE_TTL_SECONDS = 24 * 60 * 60;

export function sessionCookieName(): string {
    return getAuthConfig().secureCookies
        ? "__Host-logiflow-session"
        : "logiflow-session";
}

export function setSessionCookie(
    response: NextResponse,
    sessionId: string
): void {
    response.cookies.set(
        sessionCookieName(),
        sessionId,
        {
            httpOnly: true,
            secure: getAuthConfig().secureCookies,
            sameSite: "lax",
            path: "/",
            maxAge: COOKIE_TTL_SECONDS,
        }
    );
}

export function clearSessionCookie(
    response: NextResponse
): void {
    response.cookies.set(
        sessionCookieName(),
        "",
        {
            httpOnly: true,
            secure: getAuthConfig().secureCookies,
            sameSite: "lax",
            path: "/",
            maxAge: 0,
        }
    );
}
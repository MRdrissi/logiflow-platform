import "server-only";

import type { NextResponse } from "next/server";

import { getAuthConfig } from "@/lib/config/auth-config";

import {
    SESSION_TTL_SECONDS,
} from "@/lib/auth/session-store";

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
            maxAge: SESSION_TTL_SECONDS,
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
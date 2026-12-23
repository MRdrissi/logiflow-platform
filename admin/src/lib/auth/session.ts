import "server-only";

import { cache } from "react";
import { io } from "next/cache";
import { cookies } from "next/headers";
import { redirect } from "next/navigation";

import {
    authErrorPath,
} from "@/lib/auth/auth-error";

import {
    getSession,
    isAccessTokenUsable,
    renewSession,
    type RenewalRejection,
    type Session,
} from "@/lib/auth/session-store";

import {
    sessionCookieName,
} from "@/lib/auth/session-cookie";

import {
    exchangeRefreshToken,
} from "@/lib/auth/session-renewal";

import {
    hasAdminRole,
} from "@/lib/auth/role-guard";

export type SessionState =
    | { status: "authenticated"; session: Session }
    | {
        status:
            | "anonymous"
            | "unavailable"
            | RenewalRejection;
    };

async function readSessionId(): Promise<string | undefined> {
    const cookieStore = await cookies();

    return cookieStore.get(sessionCookieName())?.value;
}

async function renew(
    sessionId: string,
    staleAccessToken: string
): Promise<SessionState> {
    const result = await renewSession(
        sessionId,
        staleAccessToken,
        exchangeRefreshToken
    );

    if (result !== "renewed") {
        return { status: result };
    }

    const session = getSession(sessionId);

    return session
        ? { status: "authenticated", session }
        : { status: "expired" };
}

/**
 * Resolves the session once per request and renews its access token
 * when it has expired.
 */
export const resolveSession = cache(
    async (): Promise<SessionState> => {
        const sessionId = await readSessionId();

        if (!sessionId) {
            return { status: "anonymous" };
        }

        // Session expiration depends on the current time: never prerender it.
        await io();

        const session = getSession(sessionId);

        if (!session) {
            return { status: "expired" };
        }

        return isAccessTokenUsable(session)
            ? { status: "authenticated", session }
            : renew(sessionId, session.accessToken);
    }
);

function requireAdmin(state: SessionState): Session {
    switch (state.status) {
        case "authenticated":
            if (!hasAdminRole(state.session.roles)) {
                redirect("/access-denied");
            }

            return state.session;

        case "forbidden":
            redirect("/access-denied");

        case "expired":
            redirect(authErrorPath("session-expired"));

        case "unavailable":
            redirect(authErrorPath("service-unavailable"));

        case "anonymous":
            redirect("/");
    }
}

export async function requireAdminSession(): Promise<Session> {
    return requireAdmin(await resolveSession());
}

/**
 * Renews a session whose access token was rejected by the API Gateway.
 *
 * Returns null when Keycloak is unavailable.
 */
export async function renewAdminSession(
    rejected: Session
): Promise<Session | null> {
    const sessionId = await readSessionId();

    const state: SessionState = sessionId
        ? await renew(sessionId, rejected.accessToken)
        : { status: "anonymous" };

    return state.status === "unavailable"
        ? null
        : requireAdmin(state);
}

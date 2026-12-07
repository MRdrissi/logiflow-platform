import "server-only";

import { cookies } from "next/headers";

import {
    getSession,
    isAccessTokenUsable,
    type Session,
} from "@/lib/auth/session-store";

import {
    sessionCookieName,
} from "@/lib/auth/session-cookie";

export async function getCurrentSession(): Promise<Session | null> {
    const cookieStore = await cookies();

    const sessionId = cookieStore.get(
        sessionCookieName()
    )?.value;

    return getSession(sessionId);
}

export async function getAuthenticatedSession(): Promise<Session | null> {
    const session = await getCurrentSession();

    if (!session || !isAccessTokenUsable(session)) {
        return null;
    }

    return session;
}
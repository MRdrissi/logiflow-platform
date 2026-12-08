import "server-only";

import { createHash, randomBytes } from "node:crypto";

export const SESSION_TTL_SECONDS = 30 * 60;

const MAX_SESSIONS = 1000;

export type SessionInput = {
    subject: string;
    username: string;
    roles: readonly string[];

    accessToken: string;
    refreshToken: string | null;
    idToken: string;

    expiresIn: number;
};

export type Session = Readonly<{
    subject: string;
    username: string;
    roles: readonly string[];

    accessToken: string;
    refreshToken: string | null;
    idToken: string;

    accessTokenExpiresAt: number;
    createdAt: number;
    expiresAt: number;
}>;

const globalStore = globalThis as typeof globalThis & {
    logiflowSessions?: Map<string, Session>;
};

const sessions =
    globalStore.logiflowSessions ??=
        new Map<string, Session>();

function sessionKey(sessionId: string): string {
    return createHash("sha256")
        .update(sessionId)
        .digest("hex");
}

function isValidSessionId(sessionId: string): boolean {
    return /^[A-Za-z0-9_-]{43}$/.test(sessionId);
}

function removeExpiredSessions(): void {
    const now = Date.now();

    for (const [key, session] of sessions) {
        if (session.expiresAt <= now) {
            sessions.delete(key);
        }
    }
}

export function createSession(input: SessionInput): string {
    removeExpiredSessions();

    if (sessions.size >= MAX_SESSIONS) {
        throw new Error("Session capacity reached");
    }

    if (
        !Number.isFinite(input.expiresIn) ||
        input.expiresIn <= 0
    ) {
        throw new Error("Invalid access token expiration");
    }

    const sessionId = randomBytes(32).toString("base64url");
    const now = Date.now();

    const session: Session = {
        subject: input.subject,
        username: input.username,
        roles: [...input.roles],

        accessToken: input.accessToken,
        refreshToken: input.refreshToken,
        idToken: input.idToken,

        accessTokenExpiresAt:
            now + input.expiresIn * 1000,

        createdAt: now,

        expiresAt:
            now + SESSION_TTL_SECONDS * 1000,
    };

    sessions.set(sessionKey(sessionId), session);

    return sessionId;
}

export function getSession(
    sessionId: string | undefined
): Session | null {
    removeExpiredSessions();

    if (!sessionId || !isValidSessionId(sessionId)) {
        return null;
    }

    return sessions.get(sessionKey(sessionId)) ?? null;
}

export function deleteSession(
    sessionId: string | undefined
): void {
    if (!sessionId || !isValidSessionId(sessionId)) {
        return;
    }

    sessions.delete(sessionKey(sessionId));
}

export function isAccessTokenUsable(
    session: Session
): boolean {
    return session.accessTokenExpiresAt > Date.now();
}
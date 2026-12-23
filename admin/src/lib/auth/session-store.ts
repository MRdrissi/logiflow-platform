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

export type SessionTokens = Pick<
    SessionInput,
    | "roles"
    | "accessToken"
    | "refreshToken"
    | "idToken"
    | "expiresIn"
>;

export type RenewalRejection = "expired" | "forbidden";

export type RenewalResult =
    | "renewed"
    | "unavailable"
    | RenewalRejection;

/** Thrown when a session must not be renewed anymore. */
export class RenewalRejectedError extends Error {
    readonly reason: RenewalRejection;

    constructor(reason: RenewalRejection) {
        super(`Session renewal rejected: ${reason}`);

        this.name = "RenewalRejectedError";
        this.reason = reason;
    }
}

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
    logiflowRenewals?: Map<string, Promise<RenewalResult>>;
};

const sessions =
    globalStore.logiflowSessions ??=
        new Map<string, Session>();

const renewals =
    globalStore.logiflowRenewals ??=
        new Map<string, Promise<RenewalResult>>();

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

function accessTokenExpiration(
    expiresIn: number,
    now: number
): number {
    if (!Number.isFinite(expiresIn) || expiresIn <= 0) {
        throw new Error("Invalid access token expiration");
    }

    return now + expiresIn * 1000;
}

export function createSession(input: SessionInput): string {
    removeExpiredSessions();

    if (sessions.size >= MAX_SESSIONS) {
        throw new Error("Session capacity reached");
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
            accessTokenExpiration(input.expiresIn, now),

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

/**
 * Renews the tokens of a session without extending its lifetime.
 *
 * Concurrent requests share a single exchange. Nothing is exchanged when
 * the stale token was already replaced by another request.
 */
export function renewSession(
    sessionId: string,
    staleAccessToken: string,
    exchange: (session: Session) => Promise<SessionTokens>
): Promise<RenewalResult> {
    const key = sessionKey(sessionId);
    const pending = renewals.get(key);

    if (pending) {
        return pending;
    }

    const renewal = performRenewal(
        sessionId,
        staleAccessToken,
        exchange
    ).finally(() => renewals.delete(key));

    renewals.set(key, renewal);

    return renewal;
}

async function performRenewal(
    sessionId: string,
    staleAccessToken: string,
    exchange: (session: Session) => Promise<SessionTokens>
): Promise<RenewalResult> {
    const session = getSession(sessionId);

    if (!session) {
        return "expired";
    }

    if (session.accessToken !== staleAccessToken) {
        return "renewed";
    }

    if (!session.refreshToken) {
        deleteSession(sessionId);

        return "expired";
    }

    try {
        const tokens = await exchange(session);

        // The user may have signed out during the exchange.
        if (!getSession(sessionId)) {
            return "expired";
        }

        sessions.set(sessionKey(sessionId), {
            ...session,

            roles: [...tokens.roles],

            accessToken: tokens.accessToken,
            refreshToken: tokens.refreshToken,
            idToken: tokens.idToken,

            accessTokenExpiresAt: accessTokenExpiration(
                tokens.expiresIn,
                Date.now()
            ),
        });

        return "renewed";

    } catch (error) {
        if (error instanceof RenewalRejectedError) {
            deleteSession(sessionId);

            return error.reason;
        }

        console.error("Unable to renew the session");

        return "unavailable";
    }
}

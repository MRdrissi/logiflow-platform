import test from "node:test";
import assert from "node:assert/strict";

import {
    createSession,
    getSession,
    deleteSession,
    isAccessTokenUsable,
    renewSession,
    RenewalRejectedError,
    SESSION_TTL_SECONDS,
} from "../src/lib/auth/session-store.ts";

// Synthetic test data. No real credentials or tokens.

const input = {
    subject: "test-user",
    username: "admin-test",
    roles: ["ADMIN"],

    accessToken: "fake-access-token",
    refreshToken: "fake-refresh-token",
    idToken: "fake-id-token",

    expiresIn: 300,
};

test("creates and retrieves a session", () => {
    const id = createSession(input);

    try {
        const session = getSession(id);

        assert.ok(session);
        assert.equal(session.username, input.username);
        assert.deepEqual(session.roles, ["ADMIN"]);
        assert.equal(session.accessToken, input.accessToken);
        assert.equal(session.refreshToken, input.refreshToken);
        assert.equal(isAccessTokenUsable(session), true);
    } finally {
        deleteSession(id);
    }
});

test("generates unique session identifiers", () => {
    const first = createSession(input);
    const second = createSession(input);

    try {
        assert.notEqual(first, second);
        assert.equal(first.length, 43);
        assert.equal(second.length, 43);
    } finally {
        deleteSession(first);
        deleteSession(second);
    }
});

test("rejects missing and unknown sessions", () => {
    assert.equal(getSession(undefined), null);
    assert.equal(getSession("invalid-session"), null);
    assert.equal(getSession("a".repeat(43)), null);
});

test("deletes a session", () => {
    const id = createSession(input);

    deleteSession(id);

    assert.equal(getSession(id), null);
});

test("rejects expired sessions", (t) => {
    const now = Date.now();

    const id = createSession(input);

    t.mock.method(
        Date,
        "now",
        () => now + SESSION_TTL_SECONDS * 1000 + 1000
    );

    assert.equal(getSession(id), null);
});

test("detects an expired access token", (t) => {
    const now = Date.now();

    const id = createSession(input);

    t.mock.method(
        Date,
        "now",
        () => now + 301_000
    );

    try {
        const session = getSession(id);

        assert.ok(session);
        assert.equal(isAccessTokenUsable(session), false);
    } finally {
        deleteSession(id);
    }
});

// Session renewal

const renewedTokens = {
    roles: ["ADMIN"],
    accessToken: "renewed-access-token",
    refreshToken: "renewed-refresh-token",
    idToken: "renewed-id-token",
    expiresIn: 300,
};

test("renews tokens without extending the session", async () => {
    const id = createSession(input);
    const previous = getSession(id);

    try {
        const result = await renewSession(
            id,
            input.accessToken,
            async (session) => {
                assert.equal(
                    session.refreshToken,
                    input.refreshToken
                );

                return renewedTokens;
            }
        );

        const session = getSession(id);

        assert.equal(result, "renewed");
        assert.equal(session.accessToken, "renewed-access-token");
        assert.equal(session.refreshToken, "renewed-refresh-token");
        assert.equal(session.username, input.username);
        assert.equal(session.expiresAt, previous.expiresAt);
        assert.equal(isAccessTokenUsable(session), true);
    } finally {
        deleteSession(id);
    }
});

test("shares one exchange between concurrent requests", async () => {
    const id = createSession(input);
    let exchanges = 0;

    const renew = () => renewSession(
        id,
        input.accessToken,
        async () => {
            exchanges++;

            return renewedTokens;
        }
    );

    try {
        assert.deepEqual(
            await Promise.all([renew(), renew(), renew()]),
            ["renewed", "renewed", "renewed"]
        );

        // The stale token was already replaced.
        assert.equal(await renew(), "renewed");
        assert.equal(exchanges, 1);
    } finally {
        deleteSession(id);
    }
});

test("ends the session when renewal is rejected", async () => {
    for (const reason of ["expired", "forbidden"]) {
        const id = createSession(input);

        const result = await renewSession(
            id,
            input.accessToken,
            async () => {
                throw new RenewalRejectedError(reason);
            }
        );

        assert.equal(result, reason);
        assert.equal(getSession(id), null);
    }
});

test("keeps the session when Keycloak is unavailable", async (t) => {
    t.mock.method(console, "error", () => {});

    const id = createSession(input);

    try {
        const result = await renewSession(
            id,
            input.accessToken,
            async () => {
                throw new TypeError("fetch failed");
            }
        );

        assert.equal(result, "unavailable");
        assert.equal(
            getSession(id).accessToken,
            input.accessToken
        );
    } finally {
        deleteSession(id);
    }
});

test("does not restore a session ended during renewal", async () => {
    const id = createSession(input);

    const result = await renewSession(
        id,
        input.accessToken,
        async () => {
            deleteSession(id);

            return renewedTokens;
        }
    );

    assert.equal(result, "expired");
    assert.equal(getSession(id), null);
});

test("expires a session without a refresh token", async () => {
    const id = createSession({ ...input, refreshToken: null });

    const result = await renewSession(
        id,
        input.accessToken,
        async () => assert.fail("Unexpected exchange")
    );

    assert.equal(result, "expired");
    assert.equal(getSession(id), null);
});

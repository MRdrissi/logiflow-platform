import test from "node:test";
import assert from "node:assert/strict";

import {
    createSession,
    getSession,
    deleteSession,
    isAccessTokenUsable,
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
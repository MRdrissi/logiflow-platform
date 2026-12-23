import test from "node:test";
import assert from "node:assert/strict";

import {
    parseProfile,
} from "../src/lib/api/profile.ts";

const profile = {
    subject: "test-user",
    username: "admin-test",
    roles: ["ADMIN"],
};

test("parses the authenticated identity", () => {
    assert.deepEqual(parseProfile(profile), profile);
});

test("ignores unexpected fields", () => {
    assert.deepEqual(
        parseProfile({ ...profile, extra: "value" }),
        profile
    );
});

test("rejects incomplete or malformed identities", () => {
    const invalidBodies = [
        null,
        "text",
        [],
        {},
        { ...profile, subject: undefined },
        { ...profile, username: null },
        { ...profile, roles: "ADMIN" },
        { ...profile, roles: ["ADMIN", 1] },
    ];

    for (const body of invalidBodies) {
        assert.equal(parseProfile(body), null);
    }
});

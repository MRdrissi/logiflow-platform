import test from "node:test";
import assert from "node:assert/strict";

import {
    authErrorMessage,
    authErrorPath,
} from "../src/lib/auth/auth-error.ts";

test("returns a message for each known code", () => {
    const codes = [
        "session-expired",
        "service-unavailable",
        "sign-in-failed",
        "logout-incomplete",
    ];

    for (const code of codes) {
        assert.equal(authErrorPath(code), `/?error=${code}`);
        assert.ok(authErrorMessage(code));
    }
});

test("ignores unknown values from the URL", () => {
    const values = [
        undefined,
        "",
        "unknown",
        "toString",
        "__proto__",
        "<script>",
        ["session-expired"],
    ];

    for (const value of values) {
        assert.equal(authErrorMessage(value), null);
    }
});

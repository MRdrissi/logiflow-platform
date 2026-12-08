import test from "node:test";
import assert from "node:assert/strict";

import {
    extractRealmRoles,
    hasAdminRole,
} from "../src/lib/auth/role-guard.ts";

test("extracts Keycloak realm roles", () => {
    const claims = {
        realm_access: {
            roles: ["ADMIN", "default-roles-smartdelivery"],
        },
    };

    assert.deepEqual(
        extractRealmRoles(claims),
        ["ADMIN", "default-roles-smartdelivery"]
    );
});

test("allows ADMIN role", () => {
    assert.equal(hasAdminRole(["ADMIN"]), true);
});

test("rejects CLIENT role", () => {
    assert.equal(hasAdminRole(["CLIENT"]), false);
});

test("rejects DRIVER role", () => {
    assert.equal(hasAdminRole(["DRIVER"]), false);
});

test("rejects missing roles", () => {
    assert.equal(hasAdminRole([]), false);

    assert.deepEqual(
        extractRealmRoles({}),
        []
    );
});

test("rejects malformed roles", () => {
    const invalidClaims = [
        { realm_access: null },
        { realm_access: { roles: "ADMIN" } },
        { realm_access: { roles: ["ADMIN", 123] } },
        { realm_access: { roles: [true] } },
    ];

    for (const claims of invalidClaims) {
        const roles = extractRealmRoles(claims);

        assert.deepEqual(roles, []);
        assert.equal(hasAdminRole(roles), false);
    }
});

test("requires the exact ADMIN role", () => {
    assert.equal(hasAdminRole(["admin"]), false);
    assert.equal(hasAdminRole(["SUPER_ADMIN"]), false);
});

test("removes duplicate roles", () => {
    assert.deepEqual(
        extractRealmRoles({
            realm_access: {
                roles: ["ADMIN", "ADMIN"],
            },
        }),
        ["ADMIN"]
    );
});
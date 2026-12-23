import test from "node:test";
import assert from "node:assert/strict";

import {
    getAuthConfig,
    toServerUrl,
} from "../src/lib/config/auth-config.ts";

const local = {
    NODE_ENV: "production",
    APP_URL: "http://localhost:6063",
    OIDC_ISSUER: "http://localhost:6061/realms/smartdelivery",
    OIDC_CLIENT_ID: "nextjs-admin",
    OIDC_CLIENT_SECRET: "test-secret",
    OIDC_TRANSACTION_SECRET: Buffer.alloc(32).toString("base64url"),
};

function configure(t, values) {
    const previous = process.env;

    process.env = { ...values };
    t.after(() => { process.env = previous; });
}

test("rejects HTTP in production by default", (t) => {
    configure(t, local);

    assert.throws(() => getAuthConfig(), /HTTPS is required/);
});

test("allows local HTTP when explicitly enabled", (t) => {
    configure(t, { ...local, ALLOW_LOCAL_HTTP: "true" });

    const auth = getAuthConfig();

    assert.equal(auth.allowLocalHttp, true);
    assert.equal(auth.secureCookies, false);
    assert.equal(auth.internalOrigin, null);
});

test("rejects HTTP outside localhost even when enabled", (t) => {
    configure(t, {
        ...local,
        ALLOW_LOCAL_HTTP: "true",
        APP_URL: "http://admin.example.com",
    });

    assert.throws(() => getAuthConfig(), /HTTPS is required/);
});

test("rejects an internal HTTP address outside local use", (t) => {
    configure(t, {
        ...local,
        APP_URL: "https://admin.example.com",
        OIDC_ISSUER: "https://id.example.com/realms/smartdelivery",
        OIDC_INTERNAL_URL: "http://keycloak:6061",
    });

    assert.throws(() => getAuthConfig(), /HTTPS is required/);
});

test("uses the internal address for Keycloak only", (t) => {
    configure(t, {
        ...local,
        ALLOW_LOCAL_HTTP: "true",
        OIDC_INTERNAL_URL: "http://keycloak:6061",
    });

    const auth = getAuthConfig();

    assert.equal(
        toServerUrl(`${local.OIDC_ISSUER}/logout?a=1`, auth),
        "http://keycloak:6061/realms/smartdelivery/logout?a=1"
    );
    assert.equal(
        toServerUrl("http://localhost:6064/api/me", auth),
        "http://localhost:6064/api/me"
    );
    assert.equal(auth.issuer.href, local.OIDC_ISSUER);
});

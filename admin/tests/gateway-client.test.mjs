import test from "node:test";
import assert from "node:assert/strict";

import {
    fetchFromGateway,
} from "../src/lib/api/gateway-client.ts";

// Synthetic test data. No real credentials or tokens.

process.env.API_GATEWAY_URL = "http://gateway.test:6064";

const identity = (body) => body;

function mockFetch(t, respond) {
    return t.mock.method(globalThis, "fetch", respond);
}

function request(parse = identity) {
    return fetchFromGateway("/api/me", "fake-access-token", parse);
}

test("calls the Gateway with the Bearer token", async (t) => {
    const fetchMock = mockFetch(
        t,
        async () => Response.json({ ok: true })
    );

    assert.deepEqual(await request(), { ok: true });
    assert.equal(fetchMock.mock.callCount(), 1);

    const [url, options] = fetchMock.mock.calls[0].arguments;

    assert.equal(url.href, "http://gateway.test:6064/api/me");
    assert.equal(
        options.headers.Authorization,
        "Bearer fake-access-token"
    );
    assert.equal(options.cache, "no-store");
    assert.ok(options.signal instanceof AbortSignal);
});

test("maps HTTP errors", async (t) => {
    const failures = [
        [401, "unauthorized"],
        [403, "forbidden"],
        [302, "unavailable"],
        [404, "unavailable"],
        [503, "unavailable"],
    ];

    for (const [status, failure] of failures) {
        const fetchMock = mockFetch(
            t,
            async () => new Response(null, { status })
        );

        await assert.rejects(request(), {
            name: "GatewayError",
            failure,
        });

        fetchMock.mock.restore();
    }
});

test("maps domain errors from their code", async (t) => {
    const failures = [
        [400, "VALIDATION_ERROR", "invalid"],
        [404, "DELIVERY_NOT_FOUND", "not-found"],
        [400, undefined, "unavailable"],
        [404, undefined, "unavailable"],
        [404, "VALIDATION_ERROR", "unavailable"],
        [500, "INTERNAL_ERROR", "unavailable"],
    ];

    for (const [status, code, failure] of failures) {
        const fetchMock = mockFetch(
            t,
            async () => Response.json({ status, code }, { status })
        );

        await assert.rejects(request(), {
            name: "GatewayError",
            failure,
        });

        fetchMock.mock.restore();
    }
});

test("reports an unreachable Gateway or a timeout", async (t) => {
    const errors = [
        new TypeError("fetch failed"),
        new DOMException("Timed out", "TimeoutError"),
    ];

    for (const error of errors) {
        const fetchMock = mockFetch(t, async () => {
            throw error;
        });

        await assert.rejects(request(), { failure: "network" });

        fetchMock.mock.restore();
    }
});

test("rejects malformed and unexpected bodies", async (t) => {
    mockFetch(t, async () => new Response("not-json"));

    await assert.rejects(request(), { failure: "unavailable" });

    await assert.rejects(
        request(() => null),
        { failure: "unavailable" }
    );
});

test("never includes the token in errors", async (t) => {
    mockFetch(t, async () => new Response(null, { status: 401 }));

    await assert.rejects(request(), (error) => {
        assert.equal(
            String(error.stack).includes("fake-access-token"),
            false
        );

        return true;
    });
});

test("requires the Gateway URL", async (t) => {
    const url = process.env.API_GATEWAY_URL;
    const fetchMock = mockFetch(t, async () => Response.json({}));

    delete process.env.API_GATEWAY_URL;

    try {
        await assert.rejects(request(), /API_GATEWAY_URL/);
        assert.equal(fetchMock.mock.callCount(), 0);
    } finally {
        process.env.API_GATEWAY_URL = url;
    }
});

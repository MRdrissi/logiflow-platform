import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import {
    parseDeliveryPage,
} from "../src/lib/api/deliveries.ts";

const mock = JSON.parse(
    readFileSync(
        new URL("../mock/deliveries.json", import.meta.url),
        "utf8"
    )
);

test("mock deliveries follow the API contract", () => {
    assert.deepEqual(parseDeliveryPage(mock), mock);
});

test("mock deliveries cover several clients and every status", () => {
    const clients = new Set(mock.content.map(d => d.clientId));
    const statuses = new Set(mock.content.map(d => d.status));

    assert.ok(clients.size > 1);
    assert.deepEqual(
        [...statuses].sort(),
        ["CANCELLED", "DELIVERED", "FAILED", "IN_TRANSIT", "PICKING_UP", "REQUESTED", "SCHEDULED"]
    );
});

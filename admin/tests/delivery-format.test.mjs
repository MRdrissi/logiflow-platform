import test from "node:test";
import assert from "node:assert/strict";

import {
    deliveryStatusLabel,
    formatAmount,
    formatInstant,
    shortClientId,
} from "../src/lib/deliveries/format.ts";

test("labels statuses as in the contract", () => {
    assert.equal(deliveryStatusLabel("REQUESTED"), "Pending");
    assert.equal(deliveryStatusLabel("CANCELLED"), "Cancelled");
});

test("formats amounts with two decimals", () => {
    const amounts = [
        [0, "0.00"],
        [35, "35.00"],
        [60.5, "60.50"],
        [1250, "1,250.00"],
    ];

    for (const [amount, expected] of amounts) {
        assert.equal(
            formatAmount({ amount, currency: "MAD" }),
            expected
        );
    }
});

test("formats instants in the time zone of Morocco", () => {
    assert.equal(
        formatInstant("2026-01-10T12:00:00Z"),
        "10 Jan 26, 13:00"
    );

    // Already the next day in Morocco.
    assert.equal(
        formatInstant("2026-01-10T23:30:00Z"),
        "11 Jan 26, 00:30"
    );
});

test("shortens client IDs", () => {
    assert.equal(
        shortClientId("915fdde0-75ed-41d3-8884-bc9fa540312e"),
        "915fdde0"
    );
});

import test from "node:test";
import assert from "node:assert/strict";

import {
    parseDelayedReturns,
} from "../src/lib/api/delayed-returns.ts";

// Example of docs/contracts/driver-service/v1.md, section 6.22.
const delayed = {
    deliveryId: "a18a512b-7f91-44ac-8f07-c5e29e2db311",
    reference: "LF-20270110-0042",
    city: "Rabat",
    driver: {
        driverId: "7c2b8f0e-3f57-4f0c-9f2e-6a3d5f0c7e21",
        firstName: "Omar",
        lastName: "Idrissi",
    },
    requiredAt: "2027-01-11T11:50:00Z",
    failedAttempts: 2,
    nextAttemptAt: "2027-01-11T13:30:00Z",
};

test("reads the parcels that were not returned", () => {
    const notTried = { ...delayed, failedAttempts: 0, nextAttemptAt: null };

    assert.deepEqual(parseDelayedReturns([]), []);
    assert.deepEqual(
        parseDelayedReturns([delayed, notTried]),
        [delayed, notTried]
    );
});

test("rejects an invalid answer", () => {
    for (const invalid of [
        { ...delayed, driver: null },
        { ...delayed, city: undefined },
        { ...delayed, requiredAt: "soon" },
        { ...delayed, failedAttempts: "2" },
        { ...delayed, nextAttemptAt: undefined },
    ]) {
        assert.equal(parseDelayedReturns([invalid]), null);
    }

    assert.equal(parseDelayedReturns({}), null);
});

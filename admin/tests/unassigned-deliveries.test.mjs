import test from "node:test";
import assert from "node:assert/strict";

import {
    parseUnassignedDeliveries,
} from "../src/lib/api/unassigned-deliveries.ts";

// Example of docs/contracts/driver-service/v1.md, section 6.13.
const waiting = {
    deliveryId: "a18a512b-7f91-44ac-8f07-c5e29e2db311",
    reference: "LF-20270110-0042",
    pickupCity: "Rabat",
    pickupWindow: {
        startAt: "2027-01-11T09:45:00Z",
        endAt: "2027-01-11T10:15:00Z",
    },
    waitingSince: "2027-01-10T12:00:00Z",
    pickupMissed: false,
};

test("reads the deliveries without a driver", () => {
    const missed = { ...waiting, pickupMissed: true };

    assert.deepEqual(parseUnassignedDeliveries([]), []);
    assert.deepEqual(
        parseUnassignedDeliveries([waiting, missed]),
        [waiting, missed]
    );
});

test("rejects an invalid answer", () => {
    for (const invalid of [
        { ...waiting, pickupMissed: undefined },
        { ...waiting, pickupWindow: null },
        { ...waiting, waitingSince: "soon" },
        { ...waiting, reference: 42 },
    ]) {
        assert.equal(parseUnassignedDeliveries([invalid]), null);
    }

    assert.equal(parseUnassignedDeliveries({}), null);
});

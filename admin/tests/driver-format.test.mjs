import test from "node:test";
import assert from "node:assert/strict";

import {
    accountStatusLabel,
    availabilityLabel,
    driverName,
    vehicleName,
} from "../src/lib/drivers/format.ts";

test("names every account status and availability", () => {
    assert.deepEqual(
        ["PENDING", "SENT", "ACTIVE", "SUSPENDED"]
            .map(accountStatusLabel),
        ["Pending", "Invited", "Active", "Suspended"]
    );
    assert.deepEqual(
        ["AVAILABLE", "BUSY", "OFFLINE"].map(availabilityLabel),
        ["Available", "Busy", "Offline"]
    );
});

test("names a driver and a vehicle", () => {
    assert.equal(
        driverName({ firstName: "Hélène", lastName: "Test" }),
        "Hélène Test"
    );
    assert.equal(
        vehicleName({ brand: "Renault", model: "Kangoo" }),
        "Renault Kangoo"
    );
});

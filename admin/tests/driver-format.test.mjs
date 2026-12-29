import test from "node:test";
import assert from "node:assert/strict";

import {
    accountStatusLabel,
    availabilityLabel,
    awaitsFirstAccess,
    driverName,
    parcelCountLabel,
    shiftLabel,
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

test("describes the load and the shift", () => {
    assert.deepEqual(
        [0, 1, 4].map(parcelCountLabel),
        ["0 parcels", "1 parcel", "4 parcels"]
    );
    assert.equal(shiftLabel(null), "Not on shift");
    assert.match(
        shiftLabel("2027-01-10T12:00:00Z"),
        /^On shift since 10 Jan 27, /
    );
});

test("offers the invitation until the first access", () => {
    assert.deepEqual(
        ["PENDING", "SENT", "ACTIVE", "SUSPENDED"]
            .map(awaitsFirstAccess),
        [true, true, false, false]
    );
});

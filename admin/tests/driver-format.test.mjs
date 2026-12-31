import test from "node:test";
import assert from "node:assert/strict";

import {
    accountStatusLabel,
    activityLabel,
    availabilityLabel,
    awaitsFirstAccess,
    driverName,
    parcelCountLabel,
    progressLabel,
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

test("describes the activity and the progress of the route", () => {
    const route = { routeReference: "RT-038" };

    assert.equal(activityLabel(null), "No activity");
    assert.equal(
        activityLabel({ ...route, status: "IN_PROGRESS" }),
        "RT-038"
    );
    assert.equal(
        activityLabel({ ...route, status: "INTERRUPTED" }),
        "Interrupted"
    );
    assert.equal(
        progressLabel({ completedStops: 2, totalStops: 4 }),
        "2 of 4 stops"
    );
});

test("offers the invitation until the first access", () => {
    assert.deepEqual(
        ["PENDING", "SENT", "ACTIVE", "SUSPENDED"]
            .map(awaitsFirstAccess),
        [true, true, false, false]
    );
});

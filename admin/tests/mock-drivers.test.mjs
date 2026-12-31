import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import {
    parseDepots,
    parseDriver,
} from "../src/lib/api/drivers.ts";

const { depots, drivers } = JSON.parse(
    readFileSync(
        new URL("../mock/drivers.json", import.meta.url),
        "utf8"
    )
);

test("mock drivers and depots follow the API contract", () => {
    assert.deepEqual(parseDepots(depots), depots);

    for (const driver of drivers) {
        assert.deepEqual(parseDriver(driver), driver);
    }
});

test("mock drivers cover every status and depot", () => {
    const values = read => [...new Set(drivers.map(read))].sort();

    assert.deepEqual(
        values(driver => driver.accountStatus),
        ["ACTIVE", "PENDING", "SENT", "SUSPENDED"]
    );
    assert.deepEqual(
        values(driver => driver.availability),
        ["AVAILABLE", "BUSY", "OFFLINE"]
    );
    assert.deepEqual(
        values(driver => driver.activity?.status ?? "NONE"),
        ["INTERRUPTED", "IN_PROGRESS", "NONE"]
    );
    assert.deepEqual(
        values(driver => driver.depot.code),
        depots.map(depot => depot.code)
    );
});

test("mock drivers have unique identifiers", () => {
    const reads = [
        driver => driver.id,
        driver => driver.email,
        driver => driver.vehicle.registrationNumber,
    ];

    for (const read of reads) {
        assert.equal(new Set(drivers.map(read)).size, drivers.length);
    }
});

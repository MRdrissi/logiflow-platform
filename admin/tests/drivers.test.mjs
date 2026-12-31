import test from "node:test";
import assert from "node:assert/strict";

import {
    DEPOTS_PATH,
    driverInvitationPath,
    driverPath,
    driverRoutePath,
    driversPath,
    parseDepots,
    parseDriver,
    parseDriverPage,
    parseDriverRoute,
} from "../src/lib/api/drivers.ts";

// Synthetic fixtures from docs/contracts/driver-service/v1.md.

const id = "5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21";

const depot = {
    code: "RABAT",
    name: "Rabat depot",
    city: "Rabat",
    latitude: 34.0209,
    longitude: -6.8416,
};

const offline = {
    id,
    firstName: "Youssef",
    lastName: "Test",
    email: "youssef.test@example.com",
    phoneNumber: "+212600000003",
    depot,
    vehicle: {
        type: "CAR",
        brand: "Renault",
        model: "Kangoo",
        registrationNumber: "41235-A-1",
        maxWeightKg: 500,
        maxVolumeM3: 3,
    },
    accountStatus: "SENT",
    availability: "OFFLINE",
    shiftStartedAt: null,
    activity: null,
    load: { parcelCount: 0, weightKg: 0, volumeM3: 0 },
    version: 1,
    createdAt: "2027-01-10T12:00:00Z",
    updatedAt: "2027-01-10T12:00:00Z",
};

const busy = {
    ...offline,
    accountStatus: "ACTIVE",
    availability: "BUSY",
    shiftStartedAt: "2027-01-10T13:00:00Z",
    activity: {
        status: "IN_PROGRESS",
        routeReference: "RT-038",
        completedStops: 2,
        totalStops: 4,
        nextArrivalAt: "2027-01-10T14:58:00Z",
    },
    load: { parcelCount: 2, weightKg: 12.5, volumeM3: 0.4 },
    version: 3,
};

const page = {
    content: [offline, busy],
    page: 0,
    size: 20,
    totalElements: 2,
    totalPages: 1,
};

test("omits missing filters", () => {
    assert.equal(driversPath(), "/api/drivers");
    assert.equal(
        driversPath({ search: undefined, page: undefined }),
        "/api/drivers"
    );
});

test("sends every filter with its contract name", () => {
    const filters = {
        search: "Hélène & Test?size=100#",
        accountStatus: "ACTIVE",
        availability: "AVAILABLE",
        vehicleType: "CAR",
        page: 0,
        size: 20,
    };

    const url = new URL(
        driversPath(filters),
        "http://gateway.test"
    );

    assert.equal(url.pathname, "/api/drivers");
    assert.equal(url.hash, "");
    assert.deepEqual(
        Object.fromEntries(url.searchParams),
        { ...filters, page: "0", size: "20" }
    );
});

test("builds the depot, detail and invitation paths", () => {
    assert.equal(DEPOTS_PATH, "/api/drivers/depots");
    assert.equal(driverPath(id), `/api/drivers/${id}`);
    assert.equal(
        driverInvitationPath(id),
        `/api/drivers/${id}/invitation`
    );
});

test("rejects IDs that are not UUIDs", () => {
    const invalidIds =
        ["", "..", "me", "depots", `${id}/invitation`, `${id}?x=1`];

    for (const invalidId of invalidIds) {
        assert.equal(driverPath(invalidId), null);
        assert.equal(driverInvitationPath(invalidId), null);
        assert.equal(driverRoutePath(invalidId), null);
    }
});

test("parses offline and busy drivers", () => {
    assert.deepEqual(parseDriver(offline), offline);
    assert.deepEqual(parseDriver(busy), busy);
});

test("ignores unexpected fields", () => {
    assert.deepEqual(parseDriver({ ...busy, extra: "value" }), busy);
});

test("parses the route interrupted by a breakdown", () => {
    const interrupted = {
        ...offline,
        activity: {
            ...busy.activity,
            status: "INTERRUPTED",
            nextArrivalAt: null,
        },
    };

    assert.deepEqual(parseDriver(interrupted), interrupted);
});

test("rejects incomplete or malformed drivers", () => {
    const { vehicle, load } = offline;

    const invalidBodies = [
        null,
        "text",
        [],
        {},
        { ...offline, id: undefined },
        { ...offline, email: null },
        { ...offline, version: "1" },
        { ...offline, updatedAt: "not-a-date" },
        { ...offline, accountStatus: "UNKNOWN" },
        { ...offline, availability: "UNKNOWN" },
        { ...offline, depot: null },
        { ...offline, depot: { ...depot, latitude: null } },
        { ...offline, vehicle: { ...vehicle, type: "TRUCK" } },
        { ...offline, vehicle: { ...vehicle, maxWeightKg: "500" } },
        { ...offline, load: { ...load, volumeM3: undefined } },
        { ...offline, activity: undefined },
        { ...busy, activity: {} },
        { ...busy, activity: { ...busy.activity, status: "PAUSED" } },
        { ...busy, activity: { ...busy.activity, totalStops: "4" } },
        { ...busy, activity: { ...busy.activity, nextArrivalAt: "soon" } },
        { ...offline, shiftStartedAt: undefined },
        { ...offline, shiftStartedAt: busy.shiftStartedAt },
        { ...busy, shiftStartedAt: null },
        { ...busy, shiftStartedAt: "not-a-date" },
    ];

    for (const body of invalidBodies) {
        assert.equal(parseDriver(body), null);
    }
});

test("parses a page of drivers", () => {
    assert.deepEqual(parseDriverPage(page), page);
    assert.equal(
        parseDriverPage({ ...page, content: [offline, {}] }),
        null
    );
    assert.equal(parseDriverPage({ ...page, page: null }), null);
});

test("parses the depots", () => {
    assert.deepEqual(parseDepots([depot]), [depot]);
    assert.equal(parseDepots({ content: [depot] }), null);
    assert.equal(parseDepots([{ ...depot, code: 1 }]), null);
});

test("reads the reference and the day of a route", () => {
    const route = { reference: "RT-038", date: "2027-01-11" };

    assert.equal(driverRoutePath(id), `/api/drivers/routes/${id}`);
    assert.deepEqual(parseDriverRoute({ ...route, stops: [] }), route);
    assert.equal(parseDriverRoute({ ...route, date: "soon" }), null);
    assert.equal(parseDriverRoute({ ...route, reference: null }), null);
});

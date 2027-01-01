import test from "node:test";
import assert from "node:assert/strict";

import {
    deliveryIncidentsPath,
    parseIncidents,
} from "../src/lib/api/incidents.ts";

// Synthetic fixture from docs/contracts/driver-service/v1.md.

const id = "a18a512b-7f91-44ac-8f07-c5e29e2db311";

const omar = {
    driverId: "5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21",
    firstName: "Omar",
    lastName: "Idrissi",
};

const step = {
    type: "HANDOVER_CONFIRMED",
    occurredAt: "2027-01-11T10:09:00Z",
    deliveryId: id,
    driver: omar,
    attempt: null,
    nextAttemptAt: null,
};

const incident = {
    id: "4c1d7e2a-9b35-4f60-8a17-2e6d5c0b9f38",
    reference: "INC-014",
    scope: "ROUTE",
    reason: "VEHICLE_BREAKDOWN",
    description: null,
    reportedBy: omar,
    route: {
        id: "9f4e2b7c-6d1a-4c38-8b05-7e3f2a1d0c94",
        reference: "RT-032",
    },
    position: null,
    reportedAt: "2027-01-11T09:56:00Z",
    operations: [],
    timeline: [
        { ...step, type: "REPORTED", deliveryId: null, driver: null },
        step,
    ],
};

const parse = body => parseIncidents({ content: [body] });

test("requests the incidents of one delivery", () => {
    assert.equal(
        deliveryIncidentsPath(id),
        `/api/drivers/incidents?deliveryId=${id}&size=100`
    );
    assert.equal(deliveryIncidentsPath(`${id}&driverId=x`), null);
});

test("keeps what the delivery details show", () => {
    const [parsed] = parse(incident);

    assert.equal(parsed.reference, "INC-014");
    assert.equal(parsed.reportedBy, "Omar Idrissi");
    assert.equal(parsed.routeReference, "RT-032");
    assert.deepEqual(parsed.timeline[1], {
        type: "HANDOVER_CONFIRMED",
        occurredAt: step.occurredAt,
        deliveryId: id,
        driver: "Omar Idrissi",
    });
    assert.deepEqual(parseIncidents({ content: [] }), []);
});

test("rejects malformed incidents", () => {
    for (const body of [
        null,
        { ...incident, reason: "UNKNOWN" },
        { ...incident, reportedBy: null },
        { ...incident, route: null },
        { ...incident, timeline: null },
        { ...incident, timeline: [{ ...step, type: "UNKNOWN" }] },
        { ...incident, timeline: [{ ...step, driver: {} }] },
    ]) {
        assert.equal(parse(body), null);
    }

    assert.equal(parseIncidents({}), null);
});

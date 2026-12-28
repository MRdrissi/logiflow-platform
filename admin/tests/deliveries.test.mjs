import test from "node:test";
import assert from "node:assert/strict";

import {
    deliveriesPath,
    deliveryHistoryPath,
    deliveryPath,
    parseDelivery,
    parseDeliveryHistory,
    parseDeliveryPage,
} from "../src/lib/api/deliveries.ts";

// Synthetic fixtures from docs/contracts/delivery-service/v2.md.

const id = "a18a512b-7f91-44ac-8f07-c5e29e2db311";

const requested = {
    id,
    reference: "LF-20270110-0042",
    clientId: "915fdde0-75ed-41d3-8884-bc9fa540312e",
    pickup: {
        contact: {
            fullName: "Amal Test",
            phoneNumber: "+212600000001",
        },
        address: {
            street: "Avenue Mohammed V",
            city: "Rabat",
            postalCode: "10000",
            countryCode: "MA",
            latitude: 34.016,
            longitude: -6.835,
        },
        timeWindow: {
            startAt: "2027-01-11T09:45:00Z",
            endAt: "2027-01-11T10:15:00Z",
        },
        instructions: "Call before arrival",
    },
    destination: {
        contact: {
            fullName: "Sami Test",
            phoneNumber: "+212600000002",
        },
        address: {
            street: "Avenue Hassan II",
            city: "Salé",
            postalCode: null,
            countryCode: "MA",
            latitude: 34.038,
            longitude: -6.807,
        },
        timeWindow: {
            startAt: "2027-01-11T10:45:00Z",
            endAt: "2027-01-11T11:15:00Z",
        },
        instructions: null,
    },
    parcel: {
        category: "DOCUMENTS",
        description: "Signed documents",
        fragile: false,
        weightKg: 0.5,
        lengthCm: 32,
        widthCm: 24,
        heightCm: 2,
    },
    price: { amount: 35, currency: "MAD" },
    status: "REQUESTED",
    cancellation: null,
    version: 1,
    createdAt: "2027-01-10T12:00:00Z",
    updatedAt: "2027-01-10T12:00:00Z",
};

const cancelled = {
    ...requested,
    status: "CANCELLED",
    cancellation: {
        reason: "OTHER",
        comment: "The recipient is unavailable.",
    },
    version: 2,
    updatedAt: "2027-01-10T12:15:00Z",
};

const page = {
    content: [requested, cancelled],
    page: 0,
    size: 20,
    totalElements: 2,
    totalPages: 1,
};

const history = {
    deliveryId: id,
    events: [
        {
            type: "DeliveryCancelled",
            status: "CANCELLED",
            version: 2,
            occurredAt: "2027-01-10T12:15:00Z",
        },
        {
            type: "DeliveryCreated",
            status: "REQUESTED",
            version: 1,
            occurredAt: "2027-01-10T12:00:00Z",
        },
    ],
};

test("omits missing filters", () => {
    assert.equal(deliveriesPath(), "/api/deliveries");
    assert.equal(
        deliveriesPath({ search: undefined, statuses: [] }),
        "/api/deliveries"
    );
});

test("sends every filter with its contract name", () => {
    const filters = {
        search: "rabat",
        createdFrom: "2027-01-01T00:00:00Z",
        createdTo: "2027-01-31T23:59:59Z",
        clientId: requested.clientId,
        page: 0,
        size: 20,
        sort: "createdAt,desc",
    };

    const url = new URL(
        deliveriesPath({
            ...filters,
            statuses: ["REQUESTED", "CANCELLED"],
        }),
        "http://gateway.test"
    );

    assert.equal(url.pathname, "/api/deliveries");
    assert.deepEqual(
        url.searchParams.getAll("statuses"),
        ["REQUESTED", "CANCELLED"]
    );

    url.searchParams.delete("statuses");

    assert.deepEqual(
        Object.fromEntries(url.searchParams),
        { ...filters, page: "0", size: "20" }
    );
});

test("encodes the search text", () => {
    const search = "Salé & Rabat?size=100#";

    const url = new URL(
        deliveriesPath({ search }),
        "http://gateway.test"
    );

    assert.deepEqual([...url.searchParams], [["search", search]]);
    assert.equal(url.hash, "");
});

test("builds the detail and history paths", () => {
    assert.equal(deliveryPath(id), `/api/deliveries/${id}`);
    assert.equal(
        deliveryHistoryPath(id),
        `/api/deliveries/${id}/history`
    );
});

test("rejects IDs that are not UUIDs", () => {
    const invalidIds = [
        "",
        "..",
        "../me",
        "LF-20270110-0042",
        `${id}/history`,
        `${id}?x=1`,
        `${id}\n`,
    ];

    for (const invalidId of invalidIds) {
        assert.equal(deliveryPath(invalidId), null);
        assert.equal(deliveryHistoryPath(invalidId), null);
    }
});

test("parses a scheduled delivery and its assignment history", () => {
    const scheduled = { ...requested, status: "SCHEDULED", version: 2 };
    assert.deepEqual(parseDelivery(scheduled), scheduled);
    const steps = {
        deliveryId: requested.id,
        events: ["DeliveryReassigned", "DeliveryAssigned"].map((type, index) => ({
            type, status: "SCHEDULED", version: 3 - index, occurredAt: requested.updatedAt,
        })),
    };
    assert.deepEqual(parseDeliveryHistory(steps), steps);
});

test("parses requested and cancelled deliveries", () => {
    assert.deepEqual(parseDelivery(requested), requested);
    assert.deepEqual(parseDelivery(cancelled), cancelled);
});

test("ignores unexpected fields", () => {
    assert.deepEqual(
        parseDelivery({
            ...requested,
            extra: "value",
            parcel: { ...requested.parcel, extra: "value" },
        }),
        requested
    );
});

test("rejects incomplete or malformed deliveries", () => {
    const { pickup, parcel } = requested;

    const invalidBodies = [
        null,
        "text",
        [],
        {},
        { ...requested, id: undefined },
        { ...requested, version: "1" },
        { ...requested, createdAt: "not-a-date" },
        { ...requested, status: "UNKNOWN" },
        { ...requested, pickup: null },
        { ...requested, pickup: { ...pickup, contact: null } },
        {
            ...requested,
            pickup: {
                ...pickup,
                address: { ...pickup.address, latitude: null },
            },
        },
        { ...requested, parcel: { ...parcel, fragile: "false" } },
        { ...requested, price: { amount: 35, currency: "EUR" } },
        { ...requested, cancellation: undefined },
        { ...requested, cancellation: cancelled.cancellation },
        { ...cancelled, cancellation: null },
        {
            ...cancelled,
            cancellation: { reason: "UNKNOWN", comment: null },
        },
    ];

    for (const body of invalidBodies) {
        assert.equal(parseDelivery(body), null);
    }
});

test("parses a page of deliveries", () => {
    assert.deepEqual(parseDeliveryPage(page), page);
});

test("parses an out-of-range page with its totals", () => {
    const emptyPage = { ...page, content: [], page: 3 };

    assert.deepEqual(parseDeliveryPage(emptyPage), emptyPage);
});

test("rejects malformed pages", () => {
    const invalidBodies = [
        null,
        {},
        { ...page, content: null },
        { ...page, content: [requested, {}] },
        { ...page, totalElements: undefined },
    ];

    for (const body of invalidBodies) {
        assert.equal(parseDeliveryPage(body), null);
    }
});

test("parses the business history in the received order", () => {
    assert.deepEqual(parseDeliveryHistory(history), history);
});

test("rejects malformed histories", () => {
    const [event] = history.events;

    const invalidBodies = [
        null,
        {},
        { ...history, deliveryId: null },
        { ...history, events: {} },
        { ...history, events: [{ ...event, type: "Unknown" }] },
        { ...history, events: [{ ...event, occurredAt: null }] },
    ];

    for (const body of invalidBodies) {
        assert.equal(parseDeliveryHistory(body), null);
    }
});

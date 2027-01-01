import test from "node:test";
import assert from "node:assert/strict";

import {
    clearFiltersHref,
    countAdvancedFilters,
    deliverySearchHref,
    hasFilters,
    openDeliveryHref,
    parseDeliverySearch,
    parseOpenDelivery,
    toDeliveryFilters,
} from "../src/lib/deliveries/search-params.ts";

const clientId = "915fdde0-75ed-41d3-8884-bc9fa540312e";
const driverId = "5b0f1f0e-3f7e-4f0a-9d5c-0d7a4a8f2c11";

const defaults = {
    search: "",
    statuses: [],
    createdFrom: "",
    createdTo: "",
    clientId: "",
    driverId: "",
    alert: "",
    page: 0,
    size: 6,
    sort: "createdAt,desc",
};

const complete = {
    search: "Salé & Rabat",
    statuses: ["REQUESTED", "CANCELLED"],
    createdFrom: "2026-01-10",
    createdTo: "2026-01-11",
    clientId,
    driverId,
    alert: "DELAYED",
    page: 2,
    size: 12,
    sort: "createdAt,asc",
};

function paramsOf(href) {
    const { searchParams } = new URL(href, "http://admin.test");

    return Object.fromEntries(
        [...searchParams.keys()].map(
            name => [name, searchParams.getAll(name)]
        )
    );
}

test("uses the defaults without parameters", () => {
    assert.deepEqual(parseDeliverySearch({}), defaults);
    assert.equal(
        deliverySearchHref(defaults),
        "/dashboard/deliveries"
    );
});

test("restores a complete search from its URL", () => {
    const href = deliverySearchHref(complete, { page: 2 });

    assert.deepEqual(parseDeliverySearch(paramsOf(href)), complete);
});

test("accepts one or several statuses", () => {
    assert.deepEqual(
        parseDeliverySearch({ statuses: "CANCELLED" }).statuses,
        ["CANCELLED"]
    );
    assert.deepEqual(
        parseDeliverySearch({
            statuses: ["CANCELLED", "UNKNOWN", "CANCELLED"],
        }).statuses,
        ["CANCELLED"]
    );
});

test("replaces invalid values with the defaults", () => {
    const invalidParams = [
        { page: "0" },
        { page: "-1" },
        { page: "1.5" },
        { page: "99999999999" },
        { size: "abc" },
        { size: "10" },
        { size: "1000" },
        { sort: "price,asc" },
        { statuses: "UNKNOWN" },
        { createdFrom: "10/01/2026" },
        { createdFrom: "2026-02-30" },
        { createdTo: "2026-13-01" },
        { search: "   " },
        { driverId: "RT-038" },
        { alerts: "LATE" },
    ];

    for (const params of invalidParams) {
        assert.deepEqual(parseDeliverySearch(params), defaults);
    }
});

test("numbers the pages from 1 in the URL", () => {
    assert.equal(parseDeliverySearch({ page: "1" }).page, 0);
    assert.equal(parseDeliverySearch({ page: "3" }).page, 2);
    assert.deepEqual(
        paramsOf(deliverySearchHref(defaults, { page: 2 })),
        { page: ["3"] }
    );
});

test("returns to the first page after a change", () => {
    assert.equal(
        paramsOf(deliverySearchHref(complete, { size: 18 })).page,
        undefined
    );
});

test("opens and closes a delivery with the same criteria", () => {
    const params = paramsOf(openDeliveryHref(complete, "some-id"));

    assert.equal(parseOpenDelivery(params), "some-id");
    assert.deepEqual(parseDeliverySearch(params), complete);

    // Every other link of the page closes the delivery.
    assert.equal(
        parseOpenDelivery(paramsOf(deliverySearchHref(complete))),
        ""
    );
});

test("clears the filters but keeps the text, size and sort", () => {
    assert.deepEqual(paramsOf(clearFiltersHref(complete)), {
        search: ["Salé & Rabat"],
        size: ["12"],
        sort: ["createdAt,asc"],
    });
});

test("detects and counts the filters", () => {
    assert.equal(hasFilters(defaults), false);
    assert.equal(hasFilters({ ...defaults, page: 3 }), false);
    assert.equal(hasFilters({ ...defaults, clientId }), true);
    assert.equal(countAdvancedFilters(defaults), 0);
    assert.equal(
        countAdvancedFilters({ ...defaults, search: "Rabat" }),
        0
    );
    assert.equal(countAdvancedFilters(complete), 6);
});

test("omits unused API filters", () => {
    assert.deepEqual(toDeliveryFilters(defaults), {
        search: undefined,
        statuses: [],
        createdFrom: undefined,
        createdTo: undefined,
        clientId: undefined,
        driverId: undefined,
        alerts: [],
        page: 0,
        size: 6,
        sort: "createdAt,desc",
    });
});

test("asks for every alert with the All alerts filter", () => {
    const search = parseDeliverySearch({ alerts: "ALL" });

    assert.equal(search.alert, "ALL");
    assert.deepEqual(
        toDeliveryFilters(search).alerts,
        ["INTERRUPTED", "ABSENCE", "DELAYED", "RETURN"]
    );
    assert.deepEqual(paramsOf(deliverySearchHref(search)).alerts, ["ALL"]);
    assert.equal(countAdvancedFilters(search), 1);
});

test("sends the alert with its API name", () => {
    assert.deepEqual(toDeliveryFilters(complete).alerts, ["DELAYED"]);
    assert.deepEqual(
        paramsOf(deliverySearchHref(complete)).alerts,
        ["DELAYED"]
    );
});

test("converts Moroccan days to inclusive UTC instants", () => {
    const days = [
        // UTC+1, then UTC+0 during Ramadan.
        [
            "2026-01-10",
            "2026-01-09T23:00:00.000Z",
            "2026-01-10T22:59:59.999999999Z",
        ],
        [
            "2026-03-05",
            "2026-03-05T00:00:00.000Z",
            "2026-03-05T23:59:59.999999999Z",
        ],
        // The offset changes during these days.
        [
            "2026-02-15",
            "2026-02-14T23:00:00.000Z",
            "2026-02-15T23:59:59.999999999Z",
        ],
        [
            "2026-03-22",
            "2026-03-22T00:00:00.000Z",
            "2026-03-22T22:59:59.999999999Z",
        ],
    ];

    for (const [day, createdFrom, createdTo] of days) {
        const filters = toDeliveryFilters({
            ...defaults,
            createdFrom: day,
            createdTo: day,
        });

        assert.equal(filters.createdFrom, createdFrom);
        assert.equal(filters.createdTo, createdTo);
    }
});

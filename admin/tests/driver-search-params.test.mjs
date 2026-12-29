import test from "node:test";
import assert from "node:assert/strict";

import {
    clearFiltersHref,
    countAdvancedFilters,
    driverSearchHref,
    editDriverHref,
    hasFilters,
    openDriverHref,
    parseDriverSearch,
    parseEditedDriver,
    parseOpenDriver,
    toDriverFilters,
} from "../src/lib/drivers/search-params.ts";

const defaults = {
    search: "",
    accountStatus: "",
    availability: "",
    page: 0,
    size: 6,
};

const complete = {
    search: "Hélène & Test",
    accountStatus: "ACTIVE",
    availability: "BUSY",
    page: 2,
    size: 12,
};

function paramsOf(href) {
    return Object.fromEntries(
        new URL(href, "http://admin.test").searchParams
    );
}

test("uses the defaults without parameters", () => {
    assert.deepEqual(parseDriverSearch({}), defaults);
    assert.equal(driverSearchHref(defaults), "/dashboard/drivers");
});

test("restores a complete search from its URL", () => {
    const href = driverSearchHref(complete, { page: 2 });

    assert.deepEqual(parseDriverSearch(paramsOf(href)), complete);
});

test("replaces invalid values with the defaults", () => {
    const invalidParams = [
        { page: "0" },
        { size: "10" },
        { search: "   " },
        // The filter window submits an empty value for "All".
        { accountStatus: "" },
        { accountStatus: "UNKNOWN" },
        { availability: "available" },
    ];

    for (const params of invalidParams) {
        assert.deepEqual(parseDriverSearch(params), defaults);
    }
});

test("returns to the first page after a change", () => {
    assert.equal(
        paramsOf(driverSearchHref(complete, { size: 18 })).page,
        undefined
    );
});

test("opens and closes the form with the same criteria", () => {
    const params = paramsOf(editDriverHref(complete, "some-id"));

    assert.equal(parseEditedDriver(params), "some-id");
    assert.deepEqual(parseDriverSearch(params), complete);

    // Every other link of the page closes the form.
    assert.equal(
        parseEditedDriver(paramsOf(driverSearchHref(complete))),
        ""
    );
});

test("opens the details with the same criteria", () => {
    const params = paramsOf(openDriverHref(complete, "some-id"));

    assert.equal(parseOpenDriver(params), "some-id");
    assert.deepEqual(parseDriverSearch(params), complete);

    // The form replaces the details.
    assert.equal(
        parseOpenDriver(paramsOf(editDriverHref(complete, "some-id"))),
        ""
    );
});

test("clears the filters but keeps the text and size", () => {
    assert.deepEqual(paramsOf(clearFiltersHref(complete)), {
        search: "Hélène & Test",
        size: "12",
    });
});

test("detects and counts the filters", () => {
    assert.equal(hasFilters(defaults), false);
    assert.equal(hasFilters({ ...defaults, page: 3 }), false);
    assert.equal(hasFilters({ ...defaults, search: "Test" }), true);
    assert.equal(countAdvancedFilters(defaults), 0);
    assert.equal(countAdvancedFilters(complete), 2);
});

test("sends only the used filters to the API", () => {
    assert.deepEqual(toDriverFilters(complete), complete);
    assert.deepEqual(toDriverFilters(defaults), {
        search: undefined,
        accountStatus: undefined,
        availability: undefined,
        page: 0,
        size: 6,
    });
});

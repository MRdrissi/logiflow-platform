import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { registerHooks } from "node:module";
import { fileURLToPath } from "node:url";

import ts from "typescript";

/*
 * Renders the delivery components to HTML, without a browser or a server.
 * Node.js runs neither JSX nor the "@/" alias, so these hooks add both.
 */
registerHooks({
    resolve(specifier, context, next) {
        if (specifier === "server-only") {
            return { url: "data:text/javascript,", shortCircuit: true };
        }

        if (!specifier.startsWith("@/")) {
            const name = /^next\/\w+$/.test(specifier)
                ? `${specifier}.js`
                : specifier;

            // The HTML renderer needs the client build of React.
            return next(name, {
                ...context,
                conditions: context.conditions.filter(
                    condition => condition !== "react-server"
                ),
            });
        }

        const path = `../src/${specifier.slice(2)}`;

        for (const extension of [".ts", ".tsx"]) {
            const url = new URL(path + extension, import.meta.url);

            try {
                readFileSync(url);
                return { url: url.href, shortCircuit: true };
            } catch {
                // Try the next extension.
            }
        }

        throw new Error(`Unknown module: ${specifier}`);
    },

    load(url, context, next) {
        if (!url.endsWith(".tsx")) {
            return next(url, context);
        }

        const { outputText } = ts.transpileModule(
            readFileSync(fileURLToPath(url), "utf8"),
            {
                compilerOptions: {
                    jsx: ts.JsxEmit.ReactJSX,
                    module: ts.ModuleKind.ESNext,
                    target: ts.ScriptTarget.ESNext,
                },
            }
        );

        return { format: "module", source: outputText, shortCircuit: true };
    },
});

const { createElement } = await import("react");
const { renderToStaticMarkup } = await import("react-dom/server");
const { DeliveryTable } =
    await import("../src/components/deliveries/delivery-table.tsx");
const { DeliveryDetails } =
    await import("../src/components/deliveries/delivery-details.tsx");
const { AdvancedFilters } =
    await import("../src/components/deliveries/advanced-filters.tsx");
const { parseDeliverySearch } =
    await import("../src/lib/deliveries/search-params.ts");

const { content } = JSON.parse(readFileSync(
    new URL("../mock/deliveries.json", import.meta.url), "utf8"
));

const search = parseDeliverySearch({});

const [pending, scheduled, pickingUp, inTransit, delivered, cancelled] = [
    "REQUESTED", "SCHEDULED", "PICKING_UP", "IN_TRANSIT", "DELIVERED",
    "CANCELLED",
].map(status => content.find(delivery => delivery.status === status));

const failed = { ...delivered, status: "FAILED" };

function render(component, props) {
    const html = renderToStaticMarkup(createElement(component, props));

    const text = html
        .replace(/<[^>]+>/g, " ")
        .replace(/\s+/g, " ");

    return { html, text };
}

function details(delivery, events = [], route, incidents = []) {
    return render(DeliveryDetails, {
        delivery,
        route: route ?? (delivery.assignment && {
            reference: "RT-038",
            date: "2027-01-14",
        }),
        history: {
            deliveryId: delivery.id,
            events: events.map((type, index) => ({
                type,
                status: delivery.status,
                version: events.length - index,
                occurredAt: delivery.updatedAt,
            })),
        },
        incidents,
    });
}

function assertReadOnly({ html }) {
    assert.doesNotMatch(html, /<(button|form|input|select|textarea)\b/);
    assert.doesNotMatch(html, /(re)?assign (a |the )?driver|unassign/i);
}

test("the list names the driver of assigned deliveries only", () => {
    const row = delivery => render(DeliveryTable, {
        deliveries: [delivery],
        search,
    });

    assert.match(row(pending).text, /— Status Pending/);
    assert.match(row(cancelled).text, /— Status Cancelled/);
    assert.match(row(delivered).text, /— Status Delivered/);
    assert.match(row(failed).text, /— Status Failed/);
    assert.match(
        row(scheduled).text,
        new RegExp(`${scheduled.driver.name} Status Scheduled`)
    );
    assert.match(
        row(pickingUp).text,
        new RegExp(`${pickingUp.driver.name} Status Picking up`)
    );
    assert.match(
        row(inTransit).text,
        new RegExp(`${inTransit.driver.name} Status In transit`)
    );

    // The name can arrive after the assignment.
    assert.match(
        row({ ...scheduled, driver: undefined }).text,
        /Assigned Status Scheduled/
    );
});

test("a scheduled delivery shows its driver, route and assignment", () => {
    const { text } = details(
        scheduled,
        ["DeliveryAssigned", "DeliveryCreated"]
    );

    const { name, phoneNumber, vehicle } = scheduled.driver;

    for (const value of [
        "Scheduled", "Assigned driver", name, phoneNumber, vehicle,
        "RT-038, 14 Jan 27", "Driver assigned", "Delivery created",
    ]) {
        assert.ok(text.includes(value), value);
    }
});

const omar = "Omar Idrissi";
const sara = "Sara Amrani";
const day = time => `2026-01-11T${time}:00Z`;

// SFD ADM-03-C, in UTC: the delivery after the breakdown INC-014.
const late = {
    ...inTransit,
    alert: "DELAYED",
    delayMinutes: 8,
    driver: { ...inTransit.driver, name: sara },
};

const breakdown = {
    id: "4c1d7e2a-9b35-4f60-8a17-2e6d5c0b9f38",
    reference: "INC-014",
    reason: "VEHICLE_BREAKDOWN",
    description: "The van will not start.",
    reportedBy: omar,
    routeReference: "RT-032",
    reportedAt: day("08:56"),
    timeline: [
        ["REPORTED", "08:56", null, null],
        // Another delivery of the same route.
        ["REASSIGNED", "08:58", "another-delivery", "Karim Test"],
        ["TRANSFER_OPENED", "08:56", late.id, null],
        ["TRANSFER_ASSIGNED", "08:57", late.id, sara],
        ["HANDOVER_CONFIRMED", "09:09", late.id, omar],
        ["RECEIPT_CONFIRMED", "09:10", late.id, sara],
    ].map(([type, time, deliveryId, driver]) => ({
        type, occurredAt: day(time), deliveryId, driver,
    })),
};

const lateEvents = [
    ["DeliveryResumed", "IN_TRANSIT", day("09:11"), sara, {
        estimatedArrivalAt: day("09:38"), delayMinutes: 8,
    }],
    ["DeliveryInterrupted", "IN_TRANSIT", day("08:56"), omar],
    ["DeliveryCollected", "IN_TRANSIT", day("08:32"), omar],
    ["DeliveryAssigned", "SCHEDULED", "2026-01-10T15:30:00Z", omar],
    ["DeliveryCreated", "REQUESTED", "2026-01-10T11:10:00Z"],
].map(([type, status, occurredAt, name, more], index) => ({
    type, status, occurredAt, version: 5 - index,
    ...(name && { driver: { id: name, name } }),
    ...more,
}));

function lateDetails({ events = lateEvents, incidents = [breakdown] } = {}) {
    return render(DeliveryDetails, {
        delivery: late,
        route: { reference: "RT-041", date: "2026-01-11" },
        history: { deliveryId: late.id, events },
        incidents,
    });
}

test("the list shows what needs attention under the status", () => {
    const row = delivery => render(DeliveryTable, {
        deliveries: [delivery],
        search,
    }).text;

    assert.match(row(late), /In transit 8 min late/);
    assert.match(
        row({ ...late, alert: "INTERRUPTED", delayMinutes: undefined }),
        /In transit Interrupted/
    );
    assert.doesNotMatch(row(scheduled), /late|Interrupted|Absence/);
});

test("the details tell the whole story of INC-014", () => {
    const rendered = lateDetails();
    const { text } = rendered;

    for (const value of [
        "Collected 11 Jan 26, 09:32",
        "ETA 11 Jan 26, 10:38",
        `Name ${sara}`,
        "RT-041, 11 Jan 26",
        "Incident INC-014",
        "Vehicle breakdown, transfer complete",
        `Reported by ${omar}`,
    ]) {
        assert.ok(text.includes(value), value);
    }

    // Newest first, with the driver in charge.
    const story = text.slice(text.indexOf("Event history"));

    assert.match(story, new RegExp([
        `Delivery resumed \\(8 min late\\) ${sara}`,
        `Parcel received from the first driver ${sara}`,
        `Parcel given to the other driver ${omar}`,
        `Transfer planned with another driver ${sara}`,
        `Delivery interrupted ${omar}`,
        `Parcel collected ${omar}`,
        `Driver assigned ${omar}`,
        "Delivery created",
    ].join(".*")));

    assert.doesNotMatch(text, /Karim/);
    assertReadOnly(rendered);
});

test("an arrival no longer counts after another problem", () => {
    for (const type of ["DeliveryInterrupted", "DeliveryAttemptFailed"]) {
        const { text } = lateDetails({
            events: [
                {
                    type, status: "IN_TRANSIT", version: 6,
                    occurredAt: day("09:20"),
                    operation: "DROP_OFF", attempt: 1,
                },
                ...lateEvents,
            ],
        });

        assert.doesNotMatch(text, /ETA/);
    }
});

test("missing incidents keep the history readable", () => {
    const { text } = lateDetails({ incidents: "unavailable" });

    assert.match(text, /The incidents are unavailable/);
    assert.match(text, /Delivery interrupted/);
    assert.doesNotMatch(text, /INC-014/);
});

test("a missing route or contact keeps the details readable", () => {
    const { text } = details(
        { ...scheduled, driver: undefined }, [], "unavailable"
    );

    assert.match(text, /Contact details not received yet/);
    assert.match(text, /Route unavailable/);
    assert.ok(text.includes(scheduled.reference));
});

test("pending and cancelled deliveries have no driver section", () => {
    const pendingDetails = details(pending, ["DeliveryCreated"]).text;

    const cancelledDetails = details(
        cancelled,
        ["DeliveryCancelled", "DeliveryCreated"]
    ).text;

    assert.doesNotMatch(pendingDetails, /Assigned driver|Cancellation/);
    assert.doesNotMatch(cancelledDetails, /Assigned driver/);
    assert.match(cancelledDetails, /Cancellation/);
    assert.match(cancelledDetails, /Delivery cancelled/);
});

test("the administrator can only read, in every status", () => {
    const deliveries = [
        pending, scheduled, pickingUp, inTransit, delivered, failed,
        cancelled,
    ];

    assertReadOnly(render(DeliveryTable, { deliveries, search }));

    for (const delivery of deliveries) {
        assertReadOnly(details(delivery, ["DeliveryCreated"]));
    }
});

test("the filters offer the drivers and every status", () => {
    const { driverId } = scheduled.assignment;
    const { name } = scheduled.driver;

    const { html, text } = render(AdvancedFilters, {
        search,
        drivers: [{ id: driverId, name }],
    });

    for (const label of [
        "Pending", "Scheduled", "Picking up", "In transit", "Delivered",
        "Failed", "Cancelled", "Any driver", "Operational alerts",
        "All deliveries", "All alerts",
        "Interrupted", "Absence", "Delayed", "Return",
    ]) {
        assert.ok(text.includes(label), label);
    }

    assert.ok(html.includes(`<option value="${driverId}">${name}</option>`));

    assert.match(
        render(AdvancedFilters, { search, drivers: undefined }).text,
        /The list of drivers is unavailable/
    );
});

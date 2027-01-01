/*
 * Local mock of the API Gateway, read-only: serves the synthetic data of
 * deliveries.json and drivers.json with the filters, sort and pagination
 * of their contracts.
 * Development only, see docs/specs.md, section 10.
 *
 * Usage, from admin/ (restarts when a mock file changes):
 * node --watch-path=mock mock/gateway.mjs
 */

import { readFileSync } from "node:fs";
import { createServer } from "node:http";

const PORT = 6070;

function readJson(name) {
    return JSON.parse(
        readFileSync(new URL(name, import.meta.url), "utf8")
    );
}

const { content: deliveries } = readJson("./deliveries.json");
const { depots, drivers } = readJson("./drivers.json");

function formatAddress({ street, postalCode, city, countryCode }) {
    return `${street}, ${postalCode ?? ""} ${city}, ${countryCode}`;
}

function paginate(items, params) {
    const page = Number(params.get("page") ?? 0);
    const size = Number(params.get("size") ?? 20);

    return {
        content: items.slice(page * size, (page + 1) * size),
        page,
        size,
        totalElements: items.length,
        totalPages: Math.ceil(items.length / size),
    };
}

function listDeliveries(params) {
    const search = params.get("search")?.trim().toLowerCase() ?? "";
    const statuses = params.getAll("statuses");
    const clientId = params.get("clientId");
    const driverId = params.get("driverId");
    const alerts = params.getAll("alerts");
    const from = Date.parse(params.get("createdFrom") ?? "");
    const to = Date.parse(params.get("createdTo") ?? "");
    const order = params.get("sort") === "createdAt,asc" ? 1 : -1;

    if (from > to) {
        return { status: 400, code: "VALIDATION_ERROR" };
    }

    // Comparisons with a missing date (NaN) are always false.
    const matches = deliveries
        .filter(({ reference, pickup, destination, ...delivery }) => {
            const created = Date.parse(delivery.createdAt);

            const texts = [
                reference,
                formatAddress(pickup.address),
                formatAddress(destination.address),
            ];

            return !(created < from) &&
                !(created > to) &&
                (!clientId || delivery.clientId === clientId) &&
                (!driverId ||
                    delivery.assignment?.driverId === driverId) &&
                (statuses.length === 0 ||
                    statuses.includes(delivery.status)) &&
                (alerts.length === 0 ||
                    alerts.includes(delivery.alert)) &&
                texts.some(
                    text => text.toLowerCase().includes(search)
                );
        })
        .sort((a, b) => order * (
            Date.parse(a.createdAt) - Date.parse(b.createdAt)
        ));

    return paginate(matches, params);
}

/** Ignores case and accents: "helene" finds "Hélène". */
function normalize(text) {
    return text
        .normalize("NFD")
        .replace(/\p{Diacritic}/gu, "")
        .toLowerCase();
}

function sortName({ lastName, firstName }) {
    return normalize(`${lastName} ${firstName}`);
}

function listDrivers(params) {
    const search = normalize(params.get("search")?.trim() ?? "");
    const accountStatus = params.get("accountStatus");
    const availability = params.get("availability");
    const vehicleType = params.get("vehicleType");

    const matches = drivers
        .filter(driver => {
            const texts = [
                `${driver.firstName} ${driver.lastName}`,
                driver.email,
                driver.phoneNumber,
                driver.vehicle.registrationNumber,
            ];

            return (!accountStatus ||
                    driver.accountStatus === accountStatus) &&
                (!availability ||
                    driver.availability === availability) &&
                (!vehicleType ||
                    driver.vehicle.type === vehicleType) &&
                texts.some(text => normalize(text).includes(search));
        })
        .sort((a, b) => sortName(a).localeCompare(sortName(b)));

    return paginate(matches, params);
}

/** The first pending deliveries: one still waiting, one missed. */
function listUnassignedDeliveries() {
    return deliveries
        .filter(({ status }) => status === "REQUESTED")
        .slice(0, 2)
        .map(({ id, reference, pickup, createdAt }, index) => ({
            deliveryId: id,
            reference,
            pickupCity: pickup.address.city,
            pickupWindow: pickup.timeWindow,
            waitingSince: createdAt,
            pickupMissed: index === 1,
        }));
}

/** The parcel on board of the first delivery in transit. */
function listDelayedReturns() {
    return deliveries
        .filter(({ status }) => status === "IN_TRANSIT")
        .slice(0, 1)
        .map(({ id, reference, pickup, updatedAt }) => ({
            deliveryId: id,
            reference,
            city: pickup.address.city,
            driver: {
                driverId: drivers[0].id,
                firstName: drivers[0].firstName,
                lastName: drivers[0].lastName,
            },
            requiredAt: updatedAt,
            failedAttempts: 2,
            nextAttemptAt: updatedAt,
        }));
}

const NOT_FOUND = { status: 404, code: "DELIVERY_NOT_FOUND" };

const MINUTE = 60 * 1000;

function minutesBefore(instant, minutes) {
    return new Date(Date.parse(instant) - minutes * MINUTE).toISOString();
}

/** A breakdown with the parcel on board, as in the example of ADM-03-C. */
function delayedHistory({ id, createdAt, updatedAt, destination }) {
    const [next, , , first] = drivers;

    const steps = [
        ["DeliveryResumed", "IN_TRANSIT", updatedAt, next, {
            estimatedArrivalAt:
                minutesBefore(destination.timeWindow.endAt, -8),
            delayMinutes: 8,
        }],
        ["DeliveryInterrupted", "IN_TRANSIT",
            minutesBefore(updatedAt, 15), first],
        ["DeliveryCollected", "IN_TRANSIT",
            minutesBefore(updatedAt, 39), first],
        ["DeliveryPickupReached", "PICKING_UP",
            minutesBefore(updatedAt, 44), first],
        ["DeliveryPickupStarted", "PICKING_UP",
            minutesBefore(updatedAt, 60), first],
        ["DeliveryAssigned", "SCHEDULED", createdAt, first],
        ["DeliveryCreated", "REQUESTED", createdAt],
    ];

    return {
        deliveryId: id,
        events: steps.map(
            ([type, status, occurredAt, driver, details], index) => ({
                type,
                status,
                version: steps.length - index,
                occurredAt,
                ...(driver && { driver: {
                    id: driver.id,
                    name: `${driver.firstName} ${driver.lastName}`,
                } }),
                ...details,
            })
        ),
    };
}

/** Only the fields that the admin application reads. */
function listIncidents(params) {
    const [next, , , first] = drivers;

    const incidents = deliveries
        .filter(({ id, alert }) =>
            alert === "DELAYED" && id === params.get("deliveryId"))
        .map(({ id, updatedAt }) => ({
            id: "00000000-0000-4000-b000-000000000014",
            reference: "INC-014",
            reason: "VEHICLE_BREAKDOWN",
            description: "The van will not start.",
            reportedBy: first,
            route: { reference: "RT-032" },
            reportedAt: minutesBefore(updatedAt, 15),
            timeline: [
                ["REPORTED", 15, null],
                ["TRANSFER_OPENED", 15, null],
                ["TRANSFER_ASSIGNED", 14, next],
                ["HANDOVER_CONFIRMED", 2, first],
                ["RECEIPT_CONFIRMED", 1, next],
            ].map(([type, minutes, driver], index) => ({
                type,
                occurredAt: minutesBefore(updatedAt, minutes),
                deliveryId: index === 0 ? null : id,
                driver,
            })),
        }));

    return paginate(incidents, params);
}

function history(delivery) {
    const { id, status, version, createdAt, updatedAt } = delivery;

    if (delivery.alert === "DELAYED") {
        return delayedHistory(delivery);
    }

    const events = [{
        type: "DeliveryCreated",
        status: "REQUESTED",
        version: 1,
        occurredAt: createdAt,
    }];

    const steps = {
        SCHEDULED: [
            ["DeliveryAssigned", "SCHEDULED"],
            ["DeliveryReassigned", "SCHEDULED"],
        ],
        PICKING_UP: [
            ["DeliveryAssigned", "SCHEDULED"],
            ["DeliveryPickupStarted", "PICKING_UP"],
        ],
        IN_TRANSIT: [
            ["DeliveryAssigned", "SCHEDULED"],
            ["DeliveryPickupStarted", "PICKING_UP"],
            ["DeliveryPickupReached", "PICKING_UP"],
            ["DeliveryCollected", "IN_TRANSIT"],
        ],
        DELIVERED: [
            ["DeliveryAssigned", "SCHEDULED"],
            ["DeliveryPickupStarted", "PICKING_UP"],
            ["DeliveryPickupReached", "PICKING_UP"],
            ["DeliveryCollected", "IN_TRANSIT"],
            ["DeliveryDropOffStarted", "IN_TRANSIT"],
            ["DeliveryDropOffReached", "IN_TRANSIT"],
            ["DeliveryRecipientVerified", "IN_TRANSIT"],
            ["DeliveryCompleted", "DELIVERED"],
        ],
        // Two absences of the recipient, then the return.
        FAILED: [
            ["DeliveryAssigned", "SCHEDULED"],
            ["DeliveryPickupStarted", "PICKING_UP"],
            ["DeliveryPickupReached", "PICKING_UP"],
            ["DeliveryCollected", "IN_TRANSIT"],
            ...[1, 2].flatMap(attempt => [
                ["DeliveryDropOffStarted", "IN_TRANSIT"],
                ["DeliveryDropOffReached", "IN_TRANSIT"],
                ["DeliveryAttemptFailed", "IN_TRANSIT",
                    { operation: "DROP_OFF", attempt }],
            ]),
            ["DeliveryReturnRequired", "IN_TRANSIT"],
            ["DeliveryReturnStarted", "IN_TRANSIT"],
            ["DeliveryReturnReached", "IN_TRANSIT"],
            ["DeliveryReturned", "IN_TRANSIT"],
            ["DeliveryFailed", "FAILED"],
        ],
    }[status];

    if (steps) {
        steps.slice(0, version - 1).forEach(([type, stepStatus, details], index) => {
            events.unshift({
                type,
                status: stepStatus,
                version: index + 2,
                occurredAt: updatedAt,
                ...details,
            });
        });
    }

    if (status === "CANCELLED") {
        events.unshift({
            type: "DeliveryCancelled",
            status: "CANCELLED",
            version: 2,
            occurredAt: updatedAt,
        });
    }

    return { deliveryId: id, events };
}

/** Only the fields that the admin application reads. */
function readRoute(pathname) {
    const id = pathname.split("/").at(-1);
    const delivery = deliveries.find(
        ({ assignment }) => assignment?.routeId === id
    );

    return delivery
        ? {
            reference: `RT-${id.slice(-3)}`,
            date: delivery.pickup.timeWindow.startAt.slice(0, 10),
        }
        : { status: 404, code: "ROUTE_NOT_FOUND" };
}

function readDriver(pathname) {
    const [, id] = /^\/api\/drivers\/([^/]+)$/.exec(pathname) ?? [];

    return drivers.find(driver => driver.id === id) ??
        { status: 404, code: id && "DRIVER_NOT_FOUND" };
}

function readDelivery(pathname) {
    const [, id, resource] =
        /^\/api\/deliveries\/([^/]+)(\/history)?$/.exec(pathname) ?? [];

    const delivery = deliveries.find(other => other.id === id);

    if (!delivery) {
        return id ? NOT_FOUND : { status: 404 };
    }

    return resource ? history(delivery) : delivery;
}

function read(pathname, params) {
    switch (pathname) {
        case "/api/deliveries":
            return listDeliveries(params);
        case "/api/drivers":
            return listDrivers(params);
        case "/api/drivers/depots":
            return depots;
        case "/api/drivers/incidents":
            return listIncidents(params);
        case "/api/drivers/unassigned-deliveries":
            return listUnassignedDeliveries();
        case "/api/drivers/delayed-returns":
            return listDelayedReturns();
        default:
            if (pathname.startsWith("/api/drivers/routes/")) {
                return readRoute(pathname);
            }

            return pathname.startsWith("/api/drivers/")
                ? readDriver(pathname)
                : readDelivery(pathname);
    }
}

createServer((request, response) => {
    const { pathname, searchParams } =
        new URL(request.url, "http://localhost");

    let body = { status: 404 };

    if (!request.headers.authorization?.startsWith("Bearer ")) {
        body = { status: 401 };
    } else if (request.method === "GET") {
        body = read(pathname, searchParams);
    }

    // The status of a delivery is a text.
    const status = typeof body.status === "number" ? body.status : 200;

    // Never log the headers: they contain a real access token.
    console.log(request.method, request.url, status);

    response.writeHead(status, {
        "Content-Type": "application/json",
    });

    response.end(JSON.stringify(body));
}).listen(PORT, "127.0.0.1", () => {
    console.log(`Mock API Gateway: http://127.0.0.1:${PORT}`);
});

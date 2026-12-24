/*
 * Local mock of the API Gateway: serves the synthetic deliveries of
 * deliveries.json with the filters, sort and pagination of the contract,
 * their details and their history.
 * Development only, see docs/specs.md, section 10.
 *
 * Usage, from admin/ (restarts when a mock file changes):
 * node --watch-path=mock mock/gateway.mjs
 */

import { readFileSync } from "node:fs";
import { createServer } from "node:http";

const PORT = 6070;

const { content: deliveries } = JSON.parse(
    readFileSync(
        new URL("./deliveries.json", import.meta.url),
        "utf8"
    )
);

function formatAddress({ street, postalCode, city, countryCode }) {
    return `${street}, ${postalCode ?? ""} ${city}, ${countryCode}`;
}

function list(params) {
    const search = params.get("search")?.trim().toLowerCase() ?? "";
    const statuses = params.getAll("statuses");
    const clientId = params.get("clientId");
    const from = Date.parse(params.get("createdFrom") ?? "");
    const to = Date.parse(params.get("createdTo") ?? "");
    const page = Number(params.get("page") ?? 0);
    const size = Number(params.get("size") ?? 20);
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
                (statuses.length === 0 ||
                    statuses.includes(delivery.status)) &&
                texts.some(
                    text => text.toLowerCase().includes(search)
                );
        })
        .sort((a, b) => order * (
            Date.parse(a.createdAt) - Date.parse(b.createdAt)
        ));

    return {
        content: matches.slice(page * size, (page + 1) * size),
        page,
        size,
        totalElements: matches.length,
        totalPages: Math.ceil(matches.length / size),
    };
}

const NOT_FOUND = { status: 404, code: "DELIVERY_NOT_FOUND" };

function history({ id, status, createdAt, updatedAt }) {
    const events = [{
        type: "DeliveryCreated",
        status: "REQUESTED",
        version: 1,
        occurredAt: createdAt,
    }];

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

function read(pathname) {
    const [, id, resource] =
        /^\/api\/deliveries\/([^/]+)(\/history)?$/.exec(pathname) ?? [];

    const delivery = deliveries.find(other => other.id === id);

    if (!delivery) {
        return id ? NOT_FOUND : { status: 404 };
    }

    return resource ? history(delivery) : delivery;
}

createServer((request, response) => {
    const url = new URL(request.url, "http://localhost");

    let body = { status: 404 };

    if (!request.headers.authorization?.startsWith("Bearer ")) {
        body = { status: 401 };
    } else if (
        request.method === "GET" &&
        url.pathname === "/api/deliveries"
    ) {
        body = list(url.searchParams);
    } else if (request.method === "GET") {
        body = read(url.pathname);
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

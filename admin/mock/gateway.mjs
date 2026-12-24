/*
 * Local mock of the API Gateway: serves the synthetic deliveries of
 * deliveries.json. Development only, see docs/specs.md, section 10.
 *
 * Usage, from admin/: node mock/gateway.mjs
 */

import { readFileSync } from "node:fs";
import { createServer } from "node:http";

const PORT = 6070;

const deliveries = readFileSync(
    new URL("./deliveries.json", import.meta.url)
);

createServer((request, response) => {
    const { pathname } = new URL(request.url, "http://localhost");

    const authenticated =
        request.headers.authorization?.startsWith("Bearer ");

    let status = 404;

    if (!authenticated) {
        status = 401;
    } else if (
        request.method === "GET" &&
        pathname === "/api/deliveries"
    ) {
        status = 200;
    }

    // Never log the headers: they contain a real access token.
    console.log(request.method, request.url, status);

    response.writeHead(status, {
        "Content-Type": "application/json",
    });

    response.end(
        status === 200 ? deliveries : JSON.stringify({ status })
    );
}).listen(PORT, "127.0.0.1", () => {
    console.log(`Mock API Gateway: http://127.0.0.1:${PORT}`);
});

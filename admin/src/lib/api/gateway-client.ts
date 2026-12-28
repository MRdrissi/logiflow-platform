import "server-only";

const REQUEST_TIMEOUT_MS = 10_000;

export type GatewayFailure =
    | "network"
    | "unauthorized"
    | "forbidden"
    | "invalid"
    | "not-found"
    | "unavailable";

export class GatewayError extends Error {
    readonly failure: GatewayFailure;

    constructor(failure: GatewayFailure) {
        super(`API Gateway request failed: ${failure}`);

        this.name = "GatewayError";
        this.failure = failure;
    }
}

function gatewayUrl(path: string): URL {
    const baseUrl = process.env.API_GATEWAY_URL?.trim();

    if (!baseUrl) {
        throw new Error(
            "Missing environment variable: API_GATEWAY_URL"
        );
    }

    return new URL(path, baseUrl);
}

/**
 * Sends an authenticated GET request from the Next.js server.
 *
 * The parser returns null when the response body is invalid.
 */
export async function fetchFromGateway<T>(
    path: string,
    accessToken: string,
    parse: (body: unknown) => T | null
): Promise<T> {
    const url = gatewayUrl(path);

    let status: number;
    let text: string;

    try {
        const response = await fetch(url, {
            headers: {
                Accept: "application/json",
                Authorization: `Bearer ${accessToken}`,
            },
            cache: "no-store",
            redirect: "manual",
            signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
        });

        status = response.status;
        text = await response.text();

    } catch {
        throw new GatewayError("network");
    }

    if (status === 401) {
        throw new GatewayError("unauthorized");
    }

    if (status === 403) {
        throw new GatewayError("forbidden");
    }

    const body = parseJson(text);

    if (status !== 200) {
        throw new GatewayError(domainFailure(status, body));
    }

    const result = parse(body);

    if (result === null) {
        throw new GatewayError("unavailable");
    }

    return result;
}

/**
 * Relies on the error code of the service: without it, a 404 only means
 * that the Gateway has no route to a running service.
 */
function domainFailure(
    status: number,
    body: unknown
): GatewayFailure {
    const code = typeof body === "object" && body !== null
        ? (body as Record<string, unknown>).code
        : undefined;

    if (status === 400 && code === "VALIDATION_ERROR") {
        return "invalid";
    }

    if (status === 404 && code === "DELIVERY_NOT_FOUND") {
        return "not-found";
    }

    return "unavailable";
}

function parseJson(text: string): unknown {
    try {
        return JSON.parse(text);

    } catch {
        return null;
    }
}

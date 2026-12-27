import "server-only";

const READ_TIMEOUT_MS = 10_000;

// Some changes wait for Keycloak and for the invitation email.
const CHANGE_TIMEOUT_MS = 30_000;

export type GatewayFailure =
    | "network"
    | "unauthorized"
    | "forbidden"
    | "invalid"
    | "not-found"
    | "email-used"
    | "registration-used"
    | "version-conflict"
    | "driver-busy"
    | "account-activated"
    | "identity-unavailable"
    | "unavailable";

/** A request that changes data. Without it, the request is a GET. */
export type GatewayChange = {
    method: "POST" | "PUT";
    body?: object;
};

const DOMAIN_FAILURES: Record<string, GatewayFailure> = {
    "400 VALIDATION_ERROR": "invalid",
    "404 DELIVERY_NOT_FOUND": "not-found",
    "404 DRIVER_NOT_FOUND": "not-found",
    "409 EMAIL_ALREADY_USED": "email-used",
    "409 REGISTRATION_NUMBER_ALREADY_USED": "registration-used",
    "409 VERSION_CONFLICT": "version-conflict",
    "409 DRIVER_BUSY": "driver-busy",
    "409 ACCOUNT_ALREADY_ACTIVATED": "account-activated",
    "503 IDENTITY_SERVICE_UNAVAILABLE": "identity-unavailable",
};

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
 * Sends an authenticated request from the Next.js server.
 *
 * After a "network" failure, a change may still have been applied.
 *
 * The parser returns null when the response body is invalid.
 */
export async function fetchFromGateway<T>(
    path: string,
    accessToken: string,
    parse: (body: unknown) => T | null,
    change?: GatewayChange
): Promise<T> {
    const url = gatewayUrl(path);

    let status: number;
    let text: string;

    try {
        const response = await fetch(url, {
            method: change?.method ?? "GET",
            headers: {
                Accept: "application/json",
                Authorization: `Bearer ${accessToken}`,
                ...(change?.body && {
                    "Content-Type": "application/json",
                }),
            },
            body: change?.body && JSON.stringify(change.body),
            cache: "no-store",
            redirect: "manual",
            signal: AbortSignal.timeout(
                change ? CHANGE_TIMEOUT_MS : READ_TIMEOUT_MS
            ),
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

    if (status !== 200 && status !== 201) {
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

    return DOMAIN_FAILURES[`${status} ${code}`] ?? "unavailable";
}

function parseJson(text: string): unknown {
    try {
        return JSON.parse(text);

    } catch {
        return null;
    }
}

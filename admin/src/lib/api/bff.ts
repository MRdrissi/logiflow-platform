import "server-only";

import {
    fetchFromGateway,
    GatewayError,
    type GatewayChange,
} from "@/lib/api/gateway-client";

import {
    renewAdminSession,
    requireAdminSession,
} from "@/lib/auth/session";

/**
 * Calls the API Gateway for the current administrator.
 *
 * A rejected access token is renewed once, then the request is retried once.
 * This is also safe for a change: a request answered with 401 did nothing.
 *
 * A null path means an invalid ID: no such resource can exist.
 */
export async function fetchForAdmin<T>(
    path: string | null,
    parse: (body: unknown) => T | null,
    change?: GatewayChange
): Promise<T> {
    // Check the administrator first, even for an invalid ID.
    const session = await requireAdminSession();

    if (path === null) {
        throw new GatewayError("not-found");
    }

    try {
        return await fetchFromGateway(
            path,
            session.accessToken,
            parse,
            change
        );

    } catch (error) {
        if (
            !(error instanceof GatewayError) ||
            error.failure !== "unauthorized"
        ) {
            throw error;
        }
    }

    const renewed = await renewAdminSession(session);

    if (!renewed) {
        throw new GatewayError("unavailable");
    }

    return fetchFromGateway(
        path,
        renewed.accessToken,
        parse,
        change
    );
}

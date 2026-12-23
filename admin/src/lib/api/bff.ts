import "server-only";

import {
    fetchFromGateway,
    GatewayError,
} from "@/lib/api/gateway-client";

import {
    renewAdminSession,
    requireAdminSession,
} from "@/lib/auth/session";

/**
 * Calls the API Gateway for the current administrator.
 *
 * A rejected access token is renewed once, then the request is retried once.
 */
export async function fetchForAdmin<T>(
    path: string,
    parse: (body: unknown) => T | null
): Promise<T> {
    const session = await requireAdminSession();

    try {
        return await fetchFromGateway(
            path,
            session.accessToken,
            parse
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

    return fetchFromGateway(path, renewed.accessToken, parse);
}

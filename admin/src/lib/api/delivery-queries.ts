import "server-only";

import {
    fetchForAdmin,
} from "@/lib/api/bff";

import {
    deliveriesPath,
    deliveryHistoryPath,
    deliveryPath,
    parseDelivery,
    parseDeliveryHistory,
    parseDeliveryPage,
    type Delivery,
    type DeliveryFilters,
    type DeliveryHistory,
    type DeliveryPage,
} from "@/lib/api/deliveries";

import {
    GatewayError,
} from "@/lib/api/gateway-client";

import {
    requireAdminSession,
} from "@/lib/auth/session";

/*
 * Delivery reads for Server Components.
 *
 * Each function redirects a visitor who is not an administrator and throws
 * a GatewayError when the request fails.
 */

export async function listDeliveries(
    filters: DeliveryFilters = {}
): Promise<DeliveryPage> {
    return fetchForAdmin(
        deliveriesPath(filters),
        parseDeliveryPage
    );
}

export async function getDelivery(id: string): Promise<Delivery> {
    return fetchById(deliveryPath(id), parseDelivery);
}

export async function getDeliveryHistory(
    id: string
): Promise<DeliveryHistory> {
    return fetchById(
        deliveryHistoryPath(id),
        parseDeliveryHistory
    );
}

/** A null path means an invalid ID: no such delivery can exist. */
async function fetchById<T>(
    path: string | null,
    parse: (body: unknown) => T | null
): Promise<T> {
    if (path === null) {
        // Check the administrator first, as for any other request.
        await requireAdminSession();

        throw new GatewayError("not-found");
    }

    return fetchForAdmin(path, parse);
}

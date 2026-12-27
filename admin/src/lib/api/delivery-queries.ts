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
    return fetchForAdmin(deliveryPath(id), parseDelivery);
}

export async function getDeliveryHistory(
    id: string
): Promise<DeliveryHistory> {
    return fetchForAdmin(
        deliveryHistoryPath(id),
        parseDeliveryHistory
    );
}

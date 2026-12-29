import "server-only";

import {
    asRecord,
    isInstant,
    isString,
    parseList,
} from "./parsing.ts";

// Section 6.13 of docs/contracts/driver-service/v1.md.

export const UNASSIGNED_DELIVERIES_PATH =
    "/api/drivers/unassigned-deliveries";

/** Instants are ISO 8601 UTC strings. */
export type UnassignedDelivery = {
    deliveryId: string;
    reference: string;
    pickupCity: string;
    pickupWindow: { startAt: string; endAt: string };
    waitingSince: string;
    /** The system no longer looks for a driver. */
    pickupMissed: boolean;
};

export function parseUnassignedDeliveries(
    body: unknown
): UnassignedDelivery[] | null {
    return parseList(body, parseUnassignedDelivery);
}

function parseUnassignedDelivery(
    body: unknown
): UnassignedDelivery | null {
    const delivery = asRecord(body);

    const {
        deliveryId, reference, pickupCity, waitingSince, pickupMissed,
    } = delivery;

    const { startAt, endAt } = asRecord(delivery.pickupWindow);

    if (
        !isString(deliveryId) ||
        !isString(reference) ||
        !isString(pickupCity) ||
        !isInstant(startAt) ||
        !isInstant(endAt) ||
        !isInstant(waitingSince) ||
        typeof pickupMissed !== "boolean"
    ) {
        return null;
    }

    return {
        deliveryId, reference, pickupCity,
        pickupWindow: { startAt, endAt },
        waitingSince, pickupMissed,
    };
}

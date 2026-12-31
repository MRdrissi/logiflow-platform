import "server-only";

import {
    asRecord,
    isInstant,
    isNumber,
    isString,
    parseList,
} from "./parsing.ts";

// Section 6.22 of docs/contracts/driver-service/v1.md.

export const DELAYED_RETURNS_PATH = "/api/drivers/delayed-returns";

/** A parcel that its sender did not take back. Instants are ISO 8601 UTC. */
export type DelayedReturn = {
    deliveryId: string;
    reference: string;
    city: string;
    /** Keeps the parcel until the sender takes it back. */
    driver: { driverId: string; firstName: string; lastName: string };
    requiredAt: string;
    failedAttempts: number;
    nextAttemptAt: string | null;
};

export function parseDelayedReturns(
    body: unknown
): DelayedReturn[] | null {
    return parseList(body, parseDelayedReturn);
}

function parseDelayedReturn(body: unknown): DelayedReturn | null {
    const delayed = asRecord(body);

    const {
        deliveryId, reference, city, requiredAt,
        failedAttempts, nextAttemptAt,
    } = delayed;

    const { driverId, firstName, lastName } = asRecord(delayed.driver);

    if (
        !isString(deliveryId) ||
        !isString(reference) ||
        !isString(city) ||
        !isString(driverId) ||
        !isString(firstName) ||
        !isString(lastName) ||
        !isInstant(requiredAt) ||
        !isNumber(failedAttempts) ||
        (nextAttemptAt !== null && !isInstant(nextAttemptAt))
    ) {
        return null;
    }

    return {
        deliveryId, reference, city,
        driver: { driverId, firstName, lastName },
        requiredAt, failedAttempts, nextAttemptAt,
    };
}

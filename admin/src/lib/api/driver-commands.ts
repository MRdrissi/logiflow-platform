import "server-only";

import {
    fetchForAdmin,
} from "@/lib/api/bff";

import {
    driverInvitationPath,
    driverPath,
    driversPath,
    parseDriver,
    type Driver,
    type DriverInput,
    type DriverUpdate,
} from "@/lib/api/drivers";

/*
 * Driver changes for Server Actions.
 *
 * Each function redirects a visitor who is not an administrator and throws
 * a GatewayError when the request fails. The Driver Service validates the
 * submitted values.
 */

/** The invitation may still be PENDING in the returned driver. */
export async function createDriver(
    input: DriverInput
): Promise<Driver> {
    return fetchForAdmin(
        driversPath(),
        parseDriver,
        { method: "POST", body: input }
    );
}

export async function updateDriver(
    id: string,
    update: DriverUpdate
): Promise<Driver> {
    return fetchForAdmin(
        driverPath(id),
        parseDriver,
        { method: "PUT", body: update }
    );
}

export async function sendDriverInvitation(
    id: string
): Promise<Driver> {
    return fetchForAdmin(
        driverInvitationPath(id),
        parseDriver,
        { method: "POST" }
    );
}

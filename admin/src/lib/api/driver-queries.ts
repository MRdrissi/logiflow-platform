import "server-only";

import {
    fetchForAdmin,
} from "@/lib/api/bff";

import {
    DEPOTS_PATH,
    driverPath,
    driversPath,
    parseDepots,
    parseDriver,
    parseDriverPage,
    type Depot,
    type Driver,
    type DriverFilters,
    type DriverPage,
} from "@/lib/api/drivers";

/*
 * Driver reads for Server Components.
 *
 * Each function redirects a visitor who is not an administrator and throws
 * a GatewayError when the request fails.
 */

export async function listDrivers(
    filters: DriverFilters = {}
): Promise<DriverPage> {
    return fetchForAdmin(driversPath(filters), parseDriverPage);
}

export async function getDriver(id: string): Promise<Driver> {
    return fetchForAdmin(driverPath(id), parseDriver);
}

export async function listDepots(): Promise<Depot[]> {
    return fetchForAdmin(DEPOTS_PATH, parseDepots);
}

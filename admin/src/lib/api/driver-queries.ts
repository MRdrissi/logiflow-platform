import "server-only";

import {
    fetchForAdmin,
} from "@/lib/api/bff";

import {
    DEPOTS_PATH,
    driverPath,
    driverRoutePath,
    driversPath,
    parseDepots,
    parseDriver,
    parseDriverPage,
    parseDriverRoute,
    type Depot,
    type Driver,
    type DriverFilters,
    type DriverPage,
    type DriverRoute,
} from "@/lib/api/drivers";

import {
    deliveryIncidentsPath,
    parseIncidents,
    type Incident,
} from "@/lib/api/incidents";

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

export async function getDriverRoute(
    routeId: string
): Promise<DriverRoute> {
    return fetchForAdmin(driverRoutePath(routeId), parseDriverRoute);
}

export async function listDeliveryIncidents(
    deliveryId: string
): Promise<Incident[]> {
    return fetchForAdmin(
        deliveryIncidentsPath(deliveryId),
        parseIncidents
    );
}

export async function listDepots(): Promise<Depot[]> {
    return fetchForAdmin(DEPOTS_PATH, parseDepots);
}

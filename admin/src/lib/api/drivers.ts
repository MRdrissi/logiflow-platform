import "server-only";

import {
    asRecord,
    isInstant,
    isNumber,
    isOneOf,
    isString,
    isUuid,
    parseList,
    parsePage,
    type Page,
} from "./parsing.ts";

// Types and field names follow docs/contracts/driver-service/v1.md.

const DRIVERS_PATH = "/api/drivers";

export const DEPOTS_PATH = `${DRIVERS_PATH}/depots`;

const ACCOUNT_STATUSES = [
    "PENDING",
    "SENT",
    "ACTIVE",
    "SUSPENDED",
] as const;

const AVAILABILITIES = ["OFFLINE", "AVAILABLE", "BUSY"] as const;

const VEHICLE_TYPES = ["CAR"] as const;

const ACTIVITY_STATUSES = ["IN_PROGRESS", "INTERRUPTED"] as const;

export type AccountStatus = (typeof ACCOUNT_STATUSES)[number];

export type Availability = (typeof AVAILABILITIES)[number];

export type VehicleType = (typeof VEHICLE_TYPES)[number];

export type ActivityStatus = (typeof ACTIVITY_STATUSES)[number];

export type Depot = {
    code: string;
    name: string;
    city: string;
    latitude: number;
    longitude: number;
};

export type Vehicle = {
    type: VehicleType;
    brand: string;
    model: string;
    registrationNumber: string;
    maxWeightKg: number;
    maxVolumeM3: number;
};

export type DriverLoad = {
    parcelCount: number;
    weightKg: number;
    volumeM3: number;
};

/** The started route. */
export type DriverActivity = {
    status: ActivityStatus;
    routeReference: string;
    completedStops: number;
    totalStops: number;
    /** Null when the route is interrupted or has no stop left. */
    nextArrivalAt: string | null;
};

/** Instants are ISO 8601 UTC strings. */
export type Driver = {
    id: string;
    firstName: string;
    lastName: string;
    email: string;
    phoneNumber: string;
    depot: Depot;
    vehicle: Vehicle;
    accountStatus: AccountStatus;
    availability: Availability;
    shiftStartedAt: string | null;
    /** Null when no route is started. */
    activity: DriverActivity | null;
    load: DriverLoad;
    version: number;
    createdAt: string;
    updatedAt: string;
};

/** The part of a route that the delivery details show. */
export type DriverRoute = {
    reference: string;
    /** Local day in Morocco, YYYY-MM-DD. */
    date: string;
};

export type DriverPage = Page<Driver>;

/** The Driver Service applies the defaults and validates the values. */
export type DriverFilters = {
    search?: string;
    accountStatus?: AccountStatus;
    availability?: Availability;
    vehicleType?: VehicleType;
    page?: number;
    size?: number;
};

/** The fields that an administrator may submit. */
export type DriverInput = {
    firstName: string;
    lastName: string;
    email: string;
    phoneNumber: string;
    depotCode: string;
    vehicle: {
        type: VehicleType;
        brand: string;
        model: string;
        registrationNumber: string;
    };
};

/** The expected version is the one displayed in the form. */
export type DriverUpdate = DriverInput & {
    expectedVersion: number;
};

export function driversPath(filters: DriverFilters = {}): string {
    const params = new URLSearchParams();

    for (const [name, value] of Object.entries(filters)) {
        if (value !== undefined) {
            params.set(name, String(value));
        }
    }

    const query = params.toString();

    return query ? `${DRIVERS_PATH}?${query}` : DRIVERS_PATH;
}

/**
 * Returns null unless the ID is a UUID: it comes from the page URL and
 * must not change the requested Gateway path.
 */
export function driverPath(id: string): string | null {
    return isUuid(id) ? `${DRIVERS_PATH}/${id}` : null;
}

/** The ID comes from the assignment of a delivery. */
export function driverRoutePath(routeId: string): string | null {
    return isUuid(routeId) ? `${DRIVERS_PATH}/routes/${routeId}` : null;
}

export function parseDriverRoute(body: unknown): DriverRoute | null {
    const { reference, date } = asRecord(body);

    return isString(reference) && isInstant(date)
        ? { reference, date }
        : null;
}

export function driverInvitationPath(id: string): string | null {
    const path = driverPath(id);

    return path && `${path}/invitation`;
}

export function parseDriver(body: unknown): Driver | null {
    const driver = asRecord(body);

    const {
        id, firstName, lastName, email, phoneNumber,
        accountStatus, availability, shiftStartedAt,
        version, createdAt, updatedAt,
    } = driver;

    const depot = parseDepot(driver.depot);
    const vehicle = parseVehicle(driver.vehicle);
    const load = parseLoad(driver.load);

    const activity = driver.activity === null
        ? null
        : parseActivity(driver.activity);

    if (
        !isString(id) ||
        !isString(firstName) ||
        !isString(lastName) ||
        !isString(email) ||
        !isString(phoneNumber) ||
        !depot ||
        !vehicle ||
        !load ||
        // Malformed, not absent.
        (driver.activity !== null && !activity) ||
        !isOneOf(ACCOUNT_STATUSES, accountStatus) ||
        !isOneOf(AVAILABILITIES, availability) ||
        !(shiftStartedAt === null || isInstant(shiftStartedAt)) ||
        // Only an offline driver has no current shift.
        (availability === "OFFLINE") !== (shiftStartedAt === null) ||
        !isNumber(version) ||
        !isInstant(createdAt) ||
        !isInstant(updatedAt)
    ) {
        return null;
    }

    return {
        id, firstName, lastName, email, phoneNumber,
        depot, vehicle, accountStatus, availability,
        shiftStartedAt, activity, load, version, createdAt, updatedAt,
    };
}

export function parseDriverPage(body: unknown): DriverPage | null {
    return parsePage(body, parseDriver);
}

export function parseDepots(body: unknown): Depot[] | null {
    return parseList(body, parseDepot);
}

function parseDepot(body: unknown): Depot | null {
    const { code, name, city, latitude, longitude } = asRecord(body);

    if (
        !isString(code) ||
        !isString(name) ||
        !isString(city) ||
        !isNumber(latitude) ||
        !isNumber(longitude)
    ) {
        return null;
    }

    return { code, name, city, latitude, longitude };
}

function parseVehicle(body: unknown): Vehicle | null {
    const {
        type, brand, model, registrationNumber,
        maxWeightKg, maxVolumeM3,
    } = asRecord(body);

    if (
        !isOneOf(VEHICLE_TYPES, type) ||
        !isString(brand) ||
        !isString(model) ||
        !isString(registrationNumber) ||
        !isNumber(maxWeightKg) ||
        !isNumber(maxVolumeM3)
    ) {
        return null;
    }

    return {
        type, brand, model, registrationNumber,
        maxWeightKg, maxVolumeM3,
    };
}

function parseActivity(body: unknown): DriverActivity | null {
    const {
        status, routeReference, completedStops, totalStops,
        nextArrivalAt,
    } = asRecord(body);

    if (
        !isOneOf(ACTIVITY_STATUSES, status) ||
        !isString(routeReference) ||
        !isNumber(completedStops) ||
        !isNumber(totalStops) ||
        !(nextArrivalAt === null || isInstant(nextArrivalAt))
    ) {
        return null;
    }

    return {
        status, routeReference, completedStops, totalStops,
        nextArrivalAt,
    };
}

function parseLoad(body: unknown): DriverLoad | null {
    const { parcelCount, weightKg, volumeM3 } = asRecord(body);

    return isNumber(parcelCount) &&
        isNumber(weightKg) &&
        isNumber(volumeM3)
        ? { parcelCount, weightKg, volumeM3 }
        : null;
}

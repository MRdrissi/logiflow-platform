import "server-only";

import {
    asRecord,
    isInstant,
    isNumber,
    isOneOf,
    isString,
    isStringOrNull,
    isUuid,
    parseList,
    parsePage,
    type Page,
} from "./parsing.ts";

// Types and field names follow docs/contracts/delivery-service/v2.md.

const DELIVERIES_PATH = "/api/deliveries";

const DELIVERY_STATUSES = [
    "REQUESTED",
    "SCHEDULED",
    "PICKING_UP",
    "IN_TRANSIT",
    "DELIVERED",
    "FAILED",
    "CANCELLED",
] as const;

const CANCELLATION_REASONS = [
    "NO_LONGER_NEEDED",
    "INCORRECT_INFORMATION",
    "CHANGE_OF_PLANS",
    "TIMING_NO_LONGER_WORKS",
    "OTHER",
] as const;

const DELIVERY_EVENT_TYPES = [
    "DeliveryCreated",
    "DeliveryAssigned",
    "DeliveryReassigned",
    "DeliveryPickupStarted",
    "DeliveryPickupReached",
    "DeliveryCollected",
    "DeliveryDropOffStarted",
    "DeliveryDropOffReached",
    "DeliveryRecipientVerified",
    "DeliveryAttemptFailed",
    "DeliveryInterrupted",
    "DeliveryResumed",
    "DeliveryReturnRequired",
    "DeliveryReturnStarted",
    "DeliveryReturnReached",
    "DeliveryReturned",
    "DeliveryFailed",
    "DeliveryCompleted",
    "DeliveryCancelled",
] as const;

const DELIVERY_ALERTS = [
    "INTERRUPTED",
    "ABSENCE",
    "DELAYED",
    "RETURN",
] as const;

export type DeliveryStatus = (typeof DELIVERY_STATUSES)[number];

export type CancellationReason =
    (typeof CANCELLATION_REASONS)[number];

export type DeliveryEventType =
    (typeof DELIVERY_EVENT_TYPES)[number];

export type DeliveryAlert = (typeof DELIVERY_ALERTS)[number];

const DELIVERY_OPERATIONS = ["PICKUP", "DROP_OFF", "RETURN"] as const;

export type DeliveryOperation =
    (typeof DELIVERY_OPERATIONS)[number];

export type DeliverySort = "createdAt,desc" | "createdAt,asc";

export type DeliveryPoint = {
    contact: {
        fullName: string;
        phoneNumber: string;
    };
    address: {
        street: string;
        city: string;
        postalCode: string | null;
        countryCode: string;
        latitude: number;
        longitude: number;
    };
    timeWindow: {
        startAt: string;
        endAt: string;
    };
    instructions: string | null;
};

export type Parcel = {
    category: string;
    description: string;
    fragile: boolean;
    weightKg: number;
    lengthCm: number;
    widthCm: number;
    heightCm: number;
};

export type Money = {
    amount: number;
    currency: "MAD";
};

export type CancellationDetails = {
    reason: CancellationReason;
    comment: string | null;
};

export type DeliveryAssignment = {
    driverId: string;
    routeId: string;
};

export type AssignedDriver = {
    name: string;
    phoneNumber: string;
    vehicle: string;
};

/** Instants are ISO 8601 UTC strings. */
export type Delivery = {
    id: string;
    reference: string;
    clientId: string;
    pickup: DeliveryPoint;
    destination: DeliveryPoint;
    parcel: Parcel;
    price: Money;
    status: DeliveryStatus;
    cancellation: CancellationDetails | null;
    version: number;
    createdAt: string;
    updatedAt: string;
    /** Only while a driver is assigned. */
    assignment?: DeliveryAssignment;
    /** Can be missing for a short time after the assignment. */
    driver?: AssignedDriver;
    /** Only while the execution needs attention. */
    alert?: DeliveryAlert;
    /** Only with the alert DELAYED. */
    delayMinutes?: number;
};

export type DeliveryPage = Page<Delivery>;

/** The name can arrive after the driver. */
export type StepDriver = {
    id: string;
    name?: string;
};

export type DeliveryEvent = {
    type: DeliveryEventType;
    status: DeliveryStatus;
    version: number;
    occurredAt: string;
    // Only for a failed attempt.
    operation?: DeliveryOperation;
    attempt?: number;
    // Only for a resumption. The delay is 0 inside the agreed window.
    estimatedArrivalAt?: string;
    delayMinutes?: number;
    /** In charge after this step. Missing for a step of the client. */
    driver?: StepDriver;
};

export type DeliveryHistory = {
    deliveryId: string;
    events: DeliveryEvent[];
};

/** The Delivery Service applies the defaults and validates the values. */
export type DeliveryFilters = {
    statuses?: readonly DeliveryStatus[];
    search?: string;
    createdFrom?: string;
    createdTo?: string;
    clientId?: string;
    driverId?: string;
    alerts?: readonly DeliveryAlert[];
    page?: number;
    size?: number;
    sort?: DeliverySort;
};

export function deliveriesPath(
    filters: DeliveryFilters = {}
): string {
    const params = new URLSearchParams();

    const values = {
        search: filters.search,
        createdFrom: filters.createdFrom,
        createdTo: filters.createdTo,
        clientId: filters.clientId,
        driverId: filters.driverId,
        page: filters.page,
        size: filters.size,
        sort: filters.sort,
    };

    for (const [name, value] of Object.entries(values)) {
        if (value !== undefined) {
            params.set(name, String(value));
        }
    }

    for (const status of filters.statuses ?? []) {
        params.append("statuses", status);
    }

    for (const alert of filters.alerts ?? []) {
        params.append("alerts", alert);
    }

    const query = params.toString();

    return query ? `${DELIVERIES_PATH}?${query}` : DELIVERIES_PATH;
}

/**
 * Returns null unless the ID is a UUID: it comes from the page URL and
 * must not change the requested Gateway path.
 */
export function deliveryPath(id: string): string | null {
    return isUuid(id)
        ? `${DELIVERIES_PATH}/${id}`
        : null;
}

export function deliveryHistoryPath(id: string): string | null {
    const path = deliveryPath(id);

    return path && `${path}/history`;
}

export function parseDelivery(body: unknown): Delivery | null {
    const delivery = asRecord(body);

    const {
        id, reference, clientId, status,
        version, createdAt, updatedAt, alert, delayMinutes,
    } = delivery;

    const pickup = parsePoint(delivery.pickup);
    const destination = parsePoint(delivery.destination);
    const parcel = parseParcel(delivery.parcel);
    const price = parseMoney(delivery.price);

    const cancellation = delivery.cancellation === null
        ? null
        : parseCancellation(delivery.cancellation);

    // The API omits these two objects without an assignment.
    const assignment = delivery.assignment === undefined
        ? undefined
        : parseAssignment(delivery.assignment);

    const driver = delivery.driver === undefined
        ? undefined
        : parseDriver(delivery.driver);

    if (
        !isString(id) ||
        !isString(reference) ||
        !isString(clientId) ||
        !pickup ||
        !destination ||
        !parcel ||
        !price ||
        !isOneOf(DELIVERY_STATUSES, status) ||
        // Cancellation details exist only for a cancelled delivery.
        (status === "CANCELLED") !== (cancellation !== null) ||
        (delivery.cancellation !== null && !cancellation) ||
        assignment === null ||
        driver === null ||
        (alert !== undefined && !isOneOf(DELIVERY_ALERTS, alert)) ||
        (delayMinutes !== undefined && !isNumber(delayMinutes)) ||
        !isNumber(version) ||
        !isInstant(createdAt) ||
        !isInstant(updatedAt)
    ) {
        return null;
    }

    return {
        id, reference, clientId, pickup, destination, parcel,
        price, status, cancellation, version, createdAt, updatedAt,
        ...(assignment && { assignment }),
        ...(driver && { driver }),
        ...(alert && { alert }),
        ...(delayMinutes !== undefined && { delayMinutes }),
    };
}

export function parseDeliveryPage(
    body: unknown
): DeliveryPage | null {
    return parsePage(body, parseDelivery);
}

export function parseDeliveryHistory(
    body: unknown
): DeliveryHistory | null {
    const { deliveryId, events } = asRecord(body);

    const steps = parseList(events, parseEvent);

    return isString(deliveryId) && steps
        ? { deliveryId, events: steps }
        : null;
}

function parseEvent(body: unknown): DeliveryEvent | null {
    const {
        type, status, version, occurredAt, operation, attempt,
        estimatedArrivalAt, delayMinutes, driver,
    } = asRecord(body);

    const stepDriver = driver === undefined
        ? undefined
        : parseStepDriver(driver);

    if (
        stepDriver === null ||
        !isOneOf(DELIVERY_EVENT_TYPES, type) ||
        !isOneOf(DELIVERY_STATUSES, status) ||
        !isNumber(version) ||
        !isInstant(occurredAt)
    ) {
        return null;
    }

    const step = {
        type, status, version, occurredAt,
        ...(stepDriver && { driver: stepDriver }),
    };

    if (type === "DeliveryResumed") {
        return isInstant(estimatedArrivalAt) && isNumber(delayMinutes)
            ? { ...step, estimatedArrivalAt, delayMinutes }
            : null;
    }

    if (type !== "DeliveryAttemptFailed") {
        return step;
    }

    return isOneOf(DELIVERY_OPERATIONS, operation) && isNumber(attempt)
        ? { ...step, operation, attempt }
        : null;
}

function parseStepDriver(body: unknown): StepDriver | null {
    const { id, name } = asRecord(body);

    return isString(id) && (name === undefined || isString(name))
        ? { id, ...(name !== undefined && { name }) }
        : null;
}

function parsePoint(body: unknown): DeliveryPoint | null {
    const point = asRecord(body);

    const { fullName, phoneNumber } = asRecord(point.contact);
    const { startAt, endAt } = asRecord(point.timeWindow);
    const { instructions } = point;

    const {
        street, city, postalCode,
        countryCode, latitude, longitude,
    } = asRecord(point.address);

    if (
        !isString(fullName) ||
        !isString(phoneNumber) ||
        !isString(street) ||
        !isString(city) ||
        !isStringOrNull(postalCode) ||
        !isString(countryCode) ||
        !isNumber(latitude) ||
        !isNumber(longitude) ||
        !isInstant(startAt) ||
        !isInstant(endAt) ||
        !isStringOrNull(instructions)
    ) {
        return null;
    }

    return {
        contact: { fullName, phoneNumber },
        address: {
            street, city, postalCode,
            countryCode, latitude, longitude,
        },
        timeWindow: { startAt, endAt },
        instructions,
    };
}

function parseParcel(body: unknown): Parcel | null {
    const {
        category, description, fragile,
        weightKg, lengthCm, widthCm, heightCm,
    } = asRecord(body);

    if (
        !isString(category) ||
        !isString(description) ||
        typeof fragile !== "boolean" ||
        !isNumber(weightKg) ||
        !isNumber(lengthCm) ||
        !isNumber(widthCm) ||
        !isNumber(heightCm)
    ) {
        return null;
    }

    return {
        category, description, fragile,
        weightKg, lengthCm, widthCm, heightCm,
    };
}

function parseMoney(body: unknown): Money | null {
    const { amount, currency } = asRecord(body);

    return isNumber(amount) && currency === "MAD"
        ? { amount, currency }
        : null;
}

function parseAssignment(body: unknown): DeliveryAssignment | null {
    const { driverId, routeId } = asRecord(body);

    return isString(driverId) && isString(routeId)
        ? { driverId, routeId }
        : null;
}

function parseDriver(body: unknown): AssignedDriver | null {
    const { name, phoneNumber, vehicle } = asRecord(body);

    return isString(name) && isString(phoneNumber) && isString(vehicle)
        ? { name, phoneNumber, vehicle }
        : null;
}

function parseCancellation(
    body: unknown
): CancellationDetails | null {
    const { reason, comment } = asRecord(body);

    return isOneOf(CANCELLATION_REASONS, reason) &&
        isStringOrNull(comment)
        ? { reason, comment }
        : null;
}

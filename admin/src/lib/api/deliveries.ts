import "server-only";

// Types and field names follow docs/contracts/delivery-service/v2.md.

const DELIVERIES_PATH = "/api/deliveries";

const UUID_PATTERN =
    /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

const DELIVERY_STATUSES = ["REQUESTED", "CANCELLED"] as const;

const CANCELLATION_REASONS = [
    "NO_LONGER_NEEDED",
    "INCORRECT_INFORMATION",
    "CHANGE_OF_PLANS",
    "TIMING_NO_LONGER_WORKS",
    "OTHER",
] as const;

const DELIVERY_EVENT_TYPES = [
    "DeliveryCreated",
    "DeliveryCancelled",
] as const;

export type DeliveryStatus = (typeof DELIVERY_STATUSES)[number];

export type CancellationReason =
    (typeof CANCELLATION_REASONS)[number];

export type DeliveryEventType =
    (typeof DELIVERY_EVENT_TYPES)[number];

export type DeliveryTab = "ALL" | "ACTIVE" | "HISTORY";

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
};

export type DeliveryPage = {
    content: Delivery[];
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
};

export type DeliveryEvent = {
    type: DeliveryEventType;
    status: DeliveryStatus;
    version: number;
    occurredAt: string;
};

export type DeliveryHistory = {
    deliveryId: string;
    events: DeliveryEvent[];
};

/** The Delivery Service applies the defaults and validates the values. */
export type DeliveryFilters = {
    tab?: DeliveryTab;
    statuses?: readonly DeliveryStatus[];
    search?: string;
    createdFrom?: string;
    createdTo?: string;
    clientId?: string;
    page?: number;
    size?: number;
    sort?: DeliverySort;
};

export function deliveriesPath(
    filters: DeliveryFilters = {}
): string {
    const params = new URLSearchParams();

    const values = {
        tab: filters.tab,
        search: filters.search,
        createdFrom: filters.createdFrom,
        createdTo: filters.createdTo,
        clientId: filters.clientId,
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

    const query = params.toString();

    return query ? `${DELIVERIES_PATH}?${query}` : DELIVERIES_PATH;
}

/**
 * Returns null unless the ID is a UUID: it comes from the page URL and
 * must not change the requested Gateway path.
 */
export function deliveryPath(id: string): string | null {
    return UUID_PATTERN.test(id)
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
        version, createdAt, updatedAt,
    } = delivery;

    const pickup = parsePoint(delivery.pickup);
    const destination = parsePoint(delivery.destination);
    const parcel = parseParcel(delivery.parcel);
    const price = parseMoney(delivery.price);

    const cancellation = delivery.cancellation === null
        ? null
        : parseCancellation(delivery.cancellation);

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
        !isNumber(version) ||
        !isInstant(createdAt) ||
        !isInstant(updatedAt)
    ) {
        return null;
    }

    return {
        id, reference, clientId, pickup, destination, parcel,
        price, status, cancellation, version, createdAt, updatedAt,
    };
}

export function parseDeliveryPage(
    body: unknown
): DeliveryPage | null {
    const { content, page, size, totalElements, totalPages } =
        asRecord(body);

    const deliveries = parseList(content, parseDelivery);

    if (
        !deliveries ||
        !isNumber(page) ||
        !isNumber(size) ||
        !isNumber(totalElements) ||
        !isNumber(totalPages)
    ) {
        return null;
    }

    return {
        content: deliveries,
        page,
        size,
        totalElements,
        totalPages,
    };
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
    const { type, status, version, occurredAt } = asRecord(body);

    if (
        !isOneOf(DELIVERY_EVENT_TYPES, type) ||
        !isOneOf(DELIVERY_STATUSES, status) ||
        !isNumber(version) ||
        !isInstant(occurredAt)
    ) {
        return null;
    }

    return { type, status, version, occurredAt };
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

function parseCancellation(
    body: unknown
): CancellationDetails | null {
    const { reason, comment } = asRecord(body);

    return isOneOf(CANCELLATION_REASONS, reason) &&
        isStringOrNull(comment)
        ? { reason, comment }
        : null;
}

/** Rejects the whole list when one item is invalid. */
function parseList<T>(
    body: unknown,
    parse: (item: unknown) => T | null
): T[] | null {
    if (!Array.isArray(body)) {
        return null;
    }

    const items: T[] = [];

    for (const value of body) {
        const item = parse(value);

        if (item === null) {
            return null;
        }

        items.push(item);
    }

    return items;
}

/** Any other value becomes an empty record, whose fields are then rejected. */
function asRecord(value: unknown): Record<string, unknown> {
    return typeof value === "object" && value !== null
        ? value as Record<string, unknown>
        : {};
}

function isString(value: unknown): value is string {
    return typeof value === "string";
}

function isStringOrNull(value: unknown): value is string | null {
    return value === null || isString(value);
}

function isNumber(value: unknown): value is number {
    return typeof value === "number";
}

function isInstant(value: unknown): value is string {
    return isString(value) && !Number.isNaN(Date.parse(value));
}

function isOneOf<T extends string>(
    values: readonly T[],
    value: unknown
): value is T {
    return values.some(candidate => candidate === value);
}

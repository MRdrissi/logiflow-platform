import type {
    CancellationReason,
    DeliveryEventType,
    DeliveryPoint,
    DeliveryStatus,
    Money,
    Parcel,
} from "@/lib/api/deliveries";

const STATUS_LABELS: Record<DeliveryStatus, string> = {
    REQUESTED: "Pending",
    CANCELLED: "Cancelled",
};

const EVENT_LABELS: Record<DeliveryEventType, string> = {
    DeliveryCreated: "Delivery created",
    DeliveryCancelled: "Delivery cancelled",
};

const REASON_LABELS: Record<CancellationReason, string> = {
    NO_LONGER_NEEDED: "No longer needed",
    INCORRECT_INFORMATION: "Incorrect information",
    CHANGE_OF_PLANS: "Change of plans",
    TIMING_NO_LONGER_WORKS: "Timing no longer works",
    OTHER: "Other",
};

const AMOUNT_FORMAT = new Intl.NumberFormat("en-US", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
});

// The server may run in UTC: always display the local time of Morocco.
const INSTANT_FORMAT = new Intl.DateTimeFormat("en-GB", {
    day: "2-digit",
    month: "short",
    year: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "Africa/Casablanca",
});

export function deliveryStatusLabel(
    status: DeliveryStatus
): string {
    return STATUS_LABELS[status];
}

export function deliveryEventLabel(
    type: DeliveryEventType
): string {
    return EVENT_LABELS[type];
}

export function cancellationReasonLabel(
    reason: CancellationReason
): string {
    return REASON_LABELS[reason];
}

/** BOOKS becomes Books: the API may add categories. */
export function parcelCategoryLabel(category: string): string {
    return category.charAt(0) +
        category.slice(1).toLowerCase().replaceAll("_", " ");
}

/** Formats the amount only: the currency is always MAD. */
export function formatAmount(price: Money): string {
    return AMOUNT_FORMAT.format(price.amount);
}

export function formatInstant(instant: string): string {
    return INSTANT_FORMAT.format(new Date(instant));
}

/** Repeats the day only when the window ends on another one. */
export function formatTimeWindow(
    { startAt, endAt }: DeliveryPoint["timeWindow"]
): string {
    const start = formatInstant(startAt);
    const end = formatInstant(endAt);

    const [startDay] = start.split(", ");
    const [endDay, endTime] = end.split(", ");

    return `${start} – ${startDay === endDay ? endTime : end}`;
}

export function formatAddress(
    address: DeliveryPoint["address"]
): string {
    const city = [address.postalCode, address.city]
        .filter(Boolean)
        .join(" ");

    return `${address.street}, ${city}, ${address.countryCode}`;
}

export function formatParcelSize(parcel: Parcel): string {
    const { lengthCm, widthCm, heightCm } = parcel;

    return `${lengthCm} × ${widthCm} × ${heightCm} cm`;
}

/** The API identifies a client by UUID only, without a name. */
export function shortClientId(clientId: string): string {
    return clientId.slice(0, 8);
}

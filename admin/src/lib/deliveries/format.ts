import type {
    DeliveryStatus,
    Money,
} from "@/lib/api/deliveries";

const STATUS_LABELS: Record<DeliveryStatus, string> = {
    REQUESTED: "Pending",
    CANCELLED: "Cancelled",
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

/** Formats the amount only: the currency is always MAD. */
export function formatAmount(price: Money): string {
    return AMOUNT_FORMAT.format(price.amount);
}

export function formatInstant(instant: string): string {
    return INSTANT_FORMAT.format(new Date(instant));
}

/** The API identifies a client by UUID only, without a name. */
export function shortClientId(clientId: string): string {
    return clientId.slice(0, 8);
}

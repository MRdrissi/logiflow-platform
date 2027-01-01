import type {
    CancellationReason,
    Delivery,
    DeliveryAlert,
    DeliveryEvent,
    DeliveryEventType,
    DeliveryPoint,
    DeliveryStatus,
    Money,
    Parcel,
} from "@/lib/api/deliveries";

import { formatInstant } from "../format-instant.ts";

const STATUS_LABELS: Record<DeliveryStatus, string> = {
    REQUESTED: "Pending",
    SCHEDULED: "Scheduled",
    PICKING_UP: "Picking up",
    IN_TRANSIT: "In transit",
    DELIVERED: "Delivered",
    FAILED: "Failed",
    CANCELLED: "Cancelled",
};

const ALERT_LABELS: Record<DeliveryAlert, string> = {
    INTERRUPTED: "Interrupted",
    ABSENCE: "Absence",
    DELAYED: "Delayed",
    RETURN: "Return",
};

const EVENT_LABELS: Record<DeliveryEventType, string> = {
    DeliveryCreated: "Delivery created",
    DeliveryAssigned: "Driver assigned",
    DeliveryReassigned: "Assignment updated",
    DeliveryPickupStarted: "Pickup started",
    DeliveryPickupReached: "Arrived at pickup",
    DeliveryCollected: "Parcel collected",
    DeliveryDropOffStarted: "Drop-off started",
    DeliveryDropOffReached: "Arrived at drop-off",
    DeliveryRecipientVerified: "Recipient code verified",
    DeliveryAttemptFailed: "Attempt failed",
    DeliveryInterrupted: "Delivery interrupted",
    DeliveryResumed: "Delivery resumed",
    DeliveryReturnRequired: "Return planned",
    DeliveryReturnStarted: "Return started",
    DeliveryReturnReached: "Arrived at return point",
    DeliveryReturned: "Parcel returned to sender",
    DeliveryFailed: "Delivery failed",
    DeliveryCompleted: "Parcel handed over",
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

export function deliveryStatusLabel(
    status: DeliveryStatus
): string {
    return STATUS_LABELS[status];
}

export function deliveryAlertLabel(alert: DeliveryAlert): string {
    return ALERT_LABELS[alert];
}

/** What needs attention now: a delay gives its minutes. */
export function attentionLabel(
    { alert, delayMinutes }: Pick<Delivery, "alert" | "delayMinutes">
): string | undefined {
    return alert === "DELAYED" && delayMinutes
        ? `${delayMinutes} min late`
        : alert && ALERT_LABELS[alert];
}

export function deliveryEventLabel(
    {
        type, operation, attempt, delayMinutes,
    }: Pick<DeliveryEvent, "type"> & Partial<DeliveryEvent>
): string {
    if (type === "DeliveryAttemptFailed") {
        // A return is tried until it succeeds.
        if (operation === "RETURN") {
            return `Return not completed (attempt ${attempt})`;
        }

        const absent = operation === "PICKUP" ? "Sender" : "Recipient";
        return `${absent} unavailable (attempt ${attempt} of 2)`;
    }

    if (type === "DeliveryResumed" && delayMinutes) {
        return `${EVENT_LABELS[type]} (${delayMinutes} min late)`;
    }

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

const DAY_FORMAT = new Intl.DateTimeFormat("en-GB", {
    day: "2-digit",
    month: "short",
    year: "2-digit",
    timeZone: "UTC",
});

/** A day without a time (YYYY-MM-DD) is the same in every time zone. */
export function formatDay(day: string): string {
    return DAY_FORMAT.format(new Date(`${day}T00:00:00Z`));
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

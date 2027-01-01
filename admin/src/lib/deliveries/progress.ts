import type {
    Delivery,
    DeliveryEvent,
    DeliveryEventType,
} from "@/lib/api/deliveries";

import type {
    Incident,
    IncidentReason,
    IncidentStep,
    IncidentStepType,
} from "@/lib/api/incidents";

import { deliveryEventLabel } from "./format.ts";

const REASON_LABELS: Record<IncidentReason, string> = {
    VEHICLE_BREAKDOWN: "Vehicle breakdown",
    SENDER_UNAVAILABLE: "Sender unavailable",
    RECIPIENT_UNAVAILABLE: "Recipient unavailable",
    PARCEL_NOT_COMPLIANT: "Parcel not compliant",
    PARCEL_REFUSED: "Parcel refused",
    HANDOVER_FAILED: "Handover failed",
    OTHER: "Other",
};

/** State of an incident after each step. */
const STATE_LABELS: Record<IncidentStepType, string> = {
    REPORTED: "Reported",
    REASSIGNED: "Given to another driver",
    TRANSFER_OPENED: "Waiting for another driver",
    TRANSFER_ASSIGNED: "Transfer planned",
    HANDOVER_CONFIRMED: "Parcel given, receipt not confirmed",
    RECEIPT_CONFIRMED: "Transfer complete",
    ATTEMPT_RESCHEDULED: "New attempt planned",
    ATTEMPTS_EXHAUSTED: "No attempt left",
    RETURN_PLANNED: "Return planned",
    DELIVERY_FAILED: "Delivery failed",
};

/*
 * The transfer of the parcel is known by the Driver Service only. The
 * other steps of an incident are already in the history of the delivery.
 */
const TRANSFER_LABELS: Partial<Record<IncidentStepType, string>> = {
    TRANSFER_ASSIGNED: "Transfer planned with another driver",
    HANDOVER_CONFIRMED: "Parcel given to the other driver",
    RECEIPT_CONFIRMED: "Parcel received from the first driver",
};

export type HistoryLine = {
    key: string;
    occurredAt: string;
    label: string;
    driver?: string;
    tone: "default" | "warning" | "error";
};

export function incidentReasonLabel(reason: IncidentReason): string {
    return REASON_LABELS[reason];
}

/** A breakdown can concern several deliveries: read the steps of one. */
export function incidentState(
    incident: Incident,
    deliveryId: string
): string {
    const last = stepsOf(incident, deliveryId).at(-1);

    return STATE_LABELS[last?.type ?? "REPORTED"];
}

/**
 * Merges the transfers with the business events, newest first. The events
 * keep the order of the API, even if the clocks of the services differ.
 */
export function historyLines(
    events: readonly DeliveryEvent[],
    incidents: readonly Incident[],
    deliveryId: string
): HistoryLine[] {
    const transfers = incidents
        .flatMap(incident =>
            stepsOf(incident, deliveryId).flatMap(
                (step, index) => transferLine(incident, step, index)
            )
        )
        .sort((a, b) => time(b) - time(a));

    const lines: HistoryLine[] = [];

    for (const event of events) {
        while (transfers[0] && time(transfers[0]) > time(event)) {
            lines.push(transfers.shift()!);
        }

        lines.push(eventLine(event));
    }

    return [...lines, ...transfers];
}

/** The time of the latest step of this type. */
export function timeOf(
    events: readonly DeliveryEvent[],
    type: DeliveryEventType
): string | undefined {
    return events.find(event => event.type === type)?.occurredAt;
}

/**
 * The arrival given by the last resumption. It no longer counts after
 * another breakdown or an absence, nor for a parcel going back.
 */
export function expectedArrival(
    status: Delivery["status"],
    events: readonly DeliveryEvent[]
): { at: string; delayMinutes: number } | undefined {
    const last = events.find(({ type }) => [
        "DeliveryResumed",
        "DeliveryInterrupted",
        "DeliveryAttemptFailed",
    ].includes(type));

    return status === "IN_TRANSIT" &&
        last?.estimatedArrivalAt !== undefined &&
        !timeOf(events, "DeliveryReturnRequired")
        ? {
            at: last.estimatedArrivalAt,
            delayMinutes: last.delayMinutes ?? 0,
        }
        : undefined;
}

function stepsOf(
    { timeline }: Incident,
    deliveryId: string
): IncidentStep[] {
    return timeline.filter(
        step => step.deliveryId === null || step.deliveryId === deliveryId
    );
}

function transferLine(
    { id }: Incident,
    { type, occurredAt, driver }: IncidentStep,
    index: number
): HistoryLine[] {
    const label = TRANSFER_LABELS[type];

    return label === undefined ? [] : [{
        key: `${id}-${index}`,
        occurredAt,
        label,
        ...(driver && { driver }),
        tone: "default",
    }];
}

function eventLine(event: DeliveryEvent): HistoryLine {
    return {
        key: String(event.version),
        occurredAt: event.occurredAt,
        label: deliveryEventLabel(event),
        ...(event.driver?.name && { driver: event.driver.name }),
        tone: event.status === "CANCELLED" || event.status === "FAILED"
            ? "error"
            : event.type === "DeliveryInterrupted" ||
                event.type === "DeliveryAttemptFailed"
                ? "warning"
                : "default",
    };
}

function time({ occurredAt }: { occurredAt: string }): number {
    return Date.parse(occurredAt);
}

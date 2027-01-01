import "server-only";

import {
    asRecord,
    isInstant,
    isOneOf,
    isString,
    isStringOrNull,
    isUuid,
    parseList,
} from "./parsing.ts";

// Section 6.18 of docs/contracts/driver-service/v1.md.

const INCIDENT_REASONS = [
    "VEHICLE_BREAKDOWN",
    "SENDER_UNAVAILABLE",
    "RECIPIENT_UNAVAILABLE",
    "PARCEL_NOT_COMPLIANT",
    "PARCEL_REFUSED",
    "HANDOVER_FAILED",
    "OTHER",
] as const;

const INCIDENT_STEP_TYPES = [
    "REPORTED",
    "REASSIGNED",
    "TRANSFER_OPENED",
    "TRANSFER_ASSIGNED",
    "HANDOVER_CONFIRMED",
    "RECEIPT_CONFIRMED",
    "ATTEMPT_RESCHEDULED",
    "ATTEMPTS_EXHAUSTED",
    "RETURN_PLANNED",
    "DELIVERY_FAILED",
] as const;

export type IncidentReason = (typeof INCIDENT_REASONS)[number];

export type IncidentStepType = (typeof INCIDENT_STEP_TYPES)[number];

export type IncidentStep = {
    type: IncidentStepType;
    occurredAt: string;
    /** Null for the report, which can concern several deliveries. */
    deliveryId: string | null;
    /** Full name. */
    driver: string | null;
};

/** The part of an incident that the delivery details show. */
export type Incident = {
    id: string;
    reference: string;
    reason: IncidentReason;
    description: string | null;
    /** Full name of the driver. */
    reportedBy: string;
    routeReference: string;
    reportedAt: string;
    /** Oldest first. */
    timeline: IncidentStep[];
};

/** 100 is the largest page of the API. */
export function deliveryIncidentsPath(
    deliveryId: string
): string | null {
    return isUuid(deliveryId)
        ? `/api/drivers/incidents?deliveryId=${deliveryId}&size=100`
        : null;
}

/** The newest incident comes first. */
export function parseIncidents(body: unknown): Incident[] | null {
    return parseList(asRecord(body).content, parseIncident);
}

function parseIncident(body: unknown): Incident | null {
    const incident = asRecord(body);

    const { id, reference, reason, description, reportedAt } = incident;

    const reportedBy = parseName(incident.reportedBy);
    const { reference: routeReference } = asRecord(incident.route);
    const timeline = parseList(incident.timeline, parseStep);

    if (
        !isString(id) ||
        !isString(reference) ||
        !isOneOf(INCIDENT_REASONS, reason) ||
        !isStringOrNull(description) ||
        !reportedBy ||
        !isString(routeReference) ||
        !isInstant(reportedAt) ||
        !timeline
    ) {
        return null;
    }

    return {
        id, reference, reason, description,
        reportedBy, routeReference, reportedAt, timeline,
    };
}

function parseStep(body: unknown): IncidentStep | null {
    const step = asRecord(body);

    const { type, occurredAt, deliveryId } = step;
    const driver = step.driver === null ? null : parseName(step.driver);

    if (
        !isOneOf(INCIDENT_STEP_TYPES, type) ||
        !isInstant(occurredAt) ||
        !isStringOrNull(deliveryId) ||
        (step.driver !== null && !driver)
    ) {
        return null;
    }

    return { type, occurredAt, deliveryId, driver };
}

function parseName(body: unknown): string | null {
    const { firstName, lastName } = asRecord(body);

    return isString(firstName) && isString(lastName)
        ? `${firstName} ${lastName}`
        : null;
}

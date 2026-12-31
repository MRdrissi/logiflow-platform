import type {
    AccountStatus,
    Availability,
    Driver,
    DriverActivity,
    Vehicle,
    VehicleType,
} from "@/lib/api/drivers";

import { formatInstant } from "../format-instant.ts";

const ACCOUNT_STATUS_LABELS: Record<AccountStatus, string> = {
    PENDING: "Pending",
    SENT: "Invited",
    ACTIVE: "Active",
    SUSPENDED: "Suspended",
};

const AVAILABILITY_LABELS: Record<Availability, string> = {
    AVAILABLE: "Available",
    BUSY: "Busy",
    OFFLINE: "Offline",
};

const VEHICLE_TYPE_LABELS: Record<VehicleType, string> = {
    CAR: "Car",
};

export function accountStatusLabel(status: AccountStatus): string {
    return ACCOUNT_STATUS_LABELS[status];
}

export function availabilityLabel(
    availability: Availability
): string {
    return AVAILABILITY_LABELS[availability];
}

export function driverName(
    { firstName, lastName }: Pick<Driver, "firstName" | "lastName">
): string {
    return `${firstName} ${lastName}`;
}

export function vehicleName(
    { brand, model }: Pick<Vehicle, "brand" | "model">
): string {
    return `${brand} ${model}`;
}

export function vehicleTypeLabel(type: VehicleType): string {
    return VEHICLE_TYPE_LABELS[type];
}

export function parcelCountLabel(count: number): string {
    return `${count} ${count === 1 ? "parcel" : "parcels"}`;
}

/** Short text for the table. */
export function activityLabel(
    activity: DriverActivity | null
): string {
    if (!activity) {
        return "No activity";
    }

    return activity.status === "INTERRUPTED"
        ? "Interrupted"
        : activity.routeReference;
}

export function progressLabel(
    { completedStops, totalStops }: Pick<
        DriverActivity, "completedStops" | "totalStops"
    >
): string {
    return `${completedStops} of ${totalStops} ` +
        (totalStops === 1 ? "stop" : "stops");
}

export function shiftLabel(shiftStartedAt: string | null): string {
    return shiftStartedAt
        ? `On shift since ${formatInstant(shiftStartedAt)}`
        : "Not on shift";
}

/** The invitation can be sent again until the account is activated. */
export function awaitsFirstAccess(status: AccountStatus): boolean {
    return status === "PENDING" || status === "SENT";
}

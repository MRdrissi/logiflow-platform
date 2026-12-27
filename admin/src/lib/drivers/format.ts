import type {
    AccountStatus,
    Availability,
    Driver,
    Vehicle,
} from "@/lib/api/drivers";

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

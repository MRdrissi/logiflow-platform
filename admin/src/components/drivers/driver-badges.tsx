import type {
    AccountStatus,
    Availability,
} from "@/lib/api/drivers";

import {
    accountStatusLabel,
    availabilityLabel,
} from "@/lib/drivers/format";

// The two columns share no color: they are independent of each other.

const accountStyles: Record<AccountStatus, string> = {
    PENDING: "border-accent bg-surface text-accent",
    SENT: "border-accent bg-accent/10 text-accent",
    ACTIVE: "border-success bg-success/10 text-success",
    SUSPENDED: "border-error bg-error/10 text-error",
};

const availabilityStyles: Record<Availability, string> = {
    AVAILABLE: "border-primary bg-primary-container text-primary",
    BUSY: "border-warning bg-warning/10 text-warning",
    OFFLINE: "border-border bg-background text-muted",
};

export function AccountStatusBadge({
  status,
}: {
  status: AccountStatus;
}) {
    return (
        <Badge
            label={accountStatusLabel(status)}
            style={accountStyles[status]}
        />
    );
}

export function AvailabilityBadge({
  availability,
}: {
  availability: Availability;
}) {
    return (
        <Badge
            label={availabilityLabel(availability)}
            style={availabilityStyles[availability]}
        />
    );
}

/** Same width for every value: 96px fits the longest label. */
function Badge({ label, style }: { label: string; style: string }) {
    return (
        <span
            className={`inline-block min-w-24 rounded-full border
                        px-3 py-1 text-center text-xs font-medium
                        ${style}`}
        >
            {label}
        </span>
    );
}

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

/**
 * Both badges as one. The account badge is complete, and covers the start
 * of the other one by 13px: the width of its rounded end. Both have the
 * same width, including the covered part.
 */
export function DriverStatusBadge({
  accountStatus,
  availability,
}: {
  accountStatus: AccountStatus;
  availability: Availability;
}) {
    return (
        <div className="flex">
            {/* Badge colors are transparent: hide what is below. */}
            <div className="relative z-10 flex rounded-full bg-surface">
                <AccountStatusBadge status={accountStatus} />
            </div>

            <Badge
                label={availabilityLabel(availability)}
                style={availabilityStyles[availability]}
                shape="-ml-[13px] min-w-24 rounded-r-full pl-[25px]"
            />
        </div>
    );
}

/** Same width for every value: 96px fits the longest label. */
function Badge({
  label,
  style,
  shape = "min-w-24 rounded-full",
}: {
  label: string;
  style: string;
  shape?: string;
}) {
    return (
        <span
            className={`inline-block border px-3 py-1
                        text-center text-xs font-medium
                        ${shape} ${style}`}
        >
            {label}
        </span>
    );
}

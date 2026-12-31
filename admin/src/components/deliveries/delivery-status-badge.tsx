import type {
    DeliveryStatus,
} from "@/lib/api/deliveries";

import {
    deliveryStatusLabel,
} from "@/lib/deliveries/format";

const statusStyles: Record<DeliveryStatus, string> = {
    REQUESTED: "border-primary bg-primary-container text-primary",
    SCHEDULED: "border-primary bg-background text-primary",
    PICKING_UP: "border-primary bg-primary text-white",
    IN_TRANSIT: "border-primary bg-primary text-white",
    DELIVERED: "border-border bg-background text-foreground",
    FAILED: "border-error bg-background text-error",
    CANCELLED: "border-border bg-background text-muted",
};

export function DeliveryStatusBadge({
  status,
}: {
  status: DeliveryStatus;
}) {
    return (
        // Same width for every status: 84px fits the longest label.
        <span
            className={`inline-block min-w-21 rounded-full border
                        px-3 py-1 text-center text-xs font-medium
                        ${statusStyles[status]}`}
        >
            {deliveryStatusLabel(status)}
        </span>
    );
}

import type {
    Delivery,
    DeliveryStatus,
} from "@/lib/api/deliveries";

import {
    attentionLabel,
    deliveryStatusLabel,
} from "@/lib/deliveries/format";

const statusStyles: Record<DeliveryStatus, string> = {
    REQUESTED: "border-primary bg-primary-container text-primary",
    // From the assignment, the blue gets darker at each step. The lighter
    // ones have a darker border.
    SCHEDULED: "border-primary-light bg-primary-soft text-primary",
    PICKING_UP: "border-primary bg-primary-light text-white",
    IN_TRANSIT: "border-primary-medium bg-primary-medium text-white",
    DELIVERED: "border-primary bg-primary text-white",
    FAILED: "border-error bg-background text-error",
    CANCELLED: "border-border bg-background text-muted",
};

const alertStyles = {
    // Details: as on the details of a driver. The status covers the start of
    // the alert by 13px, the width of its rounded end.
    side: "-ml-[13px] min-w-28 rounded-r-full py-1 pl-[25px] pr-3 text-xs",
    // List: a smaller badge, 20px high, with 20% hidden under the status.
    stacked: "-mt-1 min-w-18 rounded-full px-2 py-0.5 text-[10px] leading-[14px]",
};

/** The status and, if something needs attention, a second badge. */
export function DeliveryStatusBadge({
  delivery,
  stacked = false,
}: {
  delivery: Delivery;
  /** Puts the alert below, for the narrow column of the list. */
  stacked?: boolean;
}) {
    const attention = attentionLabel(delivery);

    // 84px fits the longest status. Side by side, both have the same width.
    const width = attention && !stacked ? "min-w-28" : "min-w-21";

    return (
        <div
            className={`flex w-fit items-center
                        ${stacked ? "flex-col" : ""}
                        ${stacked && attention
                // Centered together, without a higher row.
                ? "lg:-my-2"
                : ""}`}
        >
            <span
                className={`relative z-10 rounded-full border px-3 py-1
                            text-center text-xs font-medium ${width}
                            ${statusStyles[delivery.status]}`}
            >
                {deliveryStatusLabel(delivery.status)}
            </span>

            {attention && (
                <span
                    className={`border border-warning bg-surface
                                text-center font-medium text-warning
                                ${stacked
                        ? alertStyles.stacked
                        : alertStyles.side}`}
                >
                    {attention}
                </span>
            )}
        </div>
    );
}

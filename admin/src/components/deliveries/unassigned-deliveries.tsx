import Link from "next/link";

import { CircleAlert, CircleCheck } from "lucide-react";

import { ErrorState } from "@/components/ui/error-state";
import { fetchForAdmin } from "@/lib/api/bff";
import { failureMessages } from "@/lib/api/failure-messages";
import { loadOrFailure } from "@/lib/api/load-or-failure";

import {
    parseUnassignedDeliveries,
    UNASSIGNED_DELIVERIES_PATH,
    type UnassignedDelivery,
} from "@/lib/api/unassigned-deliveries";

import { formatTimeWindow } from "@/lib/deliveries/format";

import {
    openDeliveryHref,
    parseDeliverySearch,
} from "@/lib/deliveries/search-params";

import { formatInstant } from "@/lib/format-instant";

/** Alert of the dashboard: the deliveries that no driver can take yet. */
export async function UnassignedDeliveries() {
    const result = await loadOrFailure(fetchForAdmin(
        UNASSIGNED_DELIVERIES_PATH,
        parseUnassignedDeliveries
    ));

    if (typeof result === "string") {
        return (
            <ErrorState
                title="Unable to load the assignment alerts"
                message={failureMessages[result]}
                retryPath="/dashboard"
            />
        );
    }

    if (result.length === 0) {
        return (
            <p className="mt-8 flex items-center gap-3 text-muted">
                <CircleCheck
                    size={20}
                    strokeWidth={2}
                    className="shrink-0 text-success"
                    aria-hidden="true"
                />

                No delivery is waiting for a driver.
            </p>
        );
    }

    return (
        <div className="surface-card mt-8">
            <h2 className="section-title flex items-center gap-3">
                <CircleAlert
                    size={24}
                    strokeWidth={2}
                    className="shrink-0 text-warning"
                    aria-hidden="true"
                />

                Deliveries without a driver
            </h2>

            <p className="mt-2 text-sm text-muted">
                The system tries again every minute until the pickup
                window closes.
            </p>

            <ul className="mt-4 divide-y divide-border">
                {result.map(delivery => (
                    <UnassignedRow
                        key={delivery.deliveryId}
                        delivery={delivery}
                    />
                ))}
            </ul>
        </div>
    );
}

function UnassignedRow({ delivery }: { delivery: UnassignedDelivery }) {
    const {
        deliveryId, reference, pickupCity, pickupWindow,
        waitingSince, pickupMissed,
    } = delivery;

    return (
        <li className="py-4 text-sm last:pb-0">
            <Link
                href={openDeliveryHref(
                    parseDeliverySearch({}),
                    deliveryId
                )}
                className="font-semibold text-primary hover:underline"
            >
                {reference}
            </Link>

            <p className="mt-1 wrap-anywhere">
                {pickupCity} · Pickup {formatTimeWindow(pickupWindow)}
            </p>

            <p
                className={`mt-1 ${pickupMissed
                    ? "font-medium text-error"
                    : "text-muted"}`}
            >
                {pickupMissed
                    ? "Pickup window missed"
                    : `Waiting since ${formatInstant(waitingSince)}`}
            </p>
        </li>
    );
}

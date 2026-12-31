import Link from "next/link";

import { CircleAlert } from "lucide-react";

import { ErrorState } from "@/components/ui/error-state";
import { fetchForAdmin } from "@/lib/api/bff";

import {
    DELAYED_RETURNS_PATH,
    parseDelayedReturns,
    type DelayedReturn,
} from "@/lib/api/delayed-returns";

import { failureMessages } from "@/lib/api/failure-messages";
import { loadOrFailure } from "@/lib/api/load-or-failure";

import {
    openDeliveryHref,
    parseDeliverySearch,
} from "@/lib/deliveries/search-params";

import { formatInstant } from "@/lib/format-instant";

/** Alert of the dashboard: the parcels that could not be given back. */
export async function DelayedReturns() {
    const result = await loadOrFailure(fetchForAdmin(
        DELAYED_RETURNS_PATH,
        parseDelayedReturns
    ));

    if (typeof result === "string") {
        return (
            <ErrorState
                title="Unable to load the return alerts"
                message={failureMessages[result]}
                retryPath="/dashboard"
            />
        );
    }

    if (result.length === 0) {
        return null;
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

                Parcels not returned
            </h2>

            <p className="mt-2 text-sm text-muted">
                The sender did not take the parcel back. The driver keeps
                it and the return stays in the route.
            </p>

            <ul className="mt-4 divide-y divide-border">
                {result.map(delayed => (
                    <DelayedReturnRow
                        key={delayed.deliveryId}
                        delayed={delayed}
                    />
                ))}
            </ul>
        </div>
    );
}

function DelayedReturnRow({ delayed }: { delayed: DelayedReturn }) {
    const {
        deliveryId, reference, city, driver,
        requiredAt, failedAttempts, nextAttemptAt,
    } = delayed;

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
                {city} · With {driver.firstName} {driver.lastName}
            </p>

            <p className="mt-1 text-muted">
                Return required {formatInstant(requiredAt)}
                {" · "}Failed attempts: {failedAttempts}
                {nextAttemptAt &&
                    ` · Next from ${formatInstant(nextAttemptAt)}`}
            </p>
        </li>
    );
}

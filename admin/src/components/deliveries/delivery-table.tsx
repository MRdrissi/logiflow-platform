import type { ReactNode } from "react";

import type {
    Delivery,
} from "@/lib/api/deliveries";

import {
    DeliveryStatusBadge,
} from "@/components/deliveries/delivery-status-badge";

import {
    formatAmount,
    formatInstant,
    shortClientId,
} from "@/lib/deliveries/format";

/*
 * Below the lg breakpoint, the columns no longer fit: each row becomes
 * a block of labelled values instead of scrolling horizontally.
 */
export function DeliveryTable({
  deliveries,
}: {
  deliveries: Delivery[];
}) {
    return (
        <div className="relative mt-6 overflow-hidden rounded-xl
                        border border-border bg-surface">

            <table className="w-full text-left text-sm
                              max-lg:block">
                <caption className="sr-only">
                    Deliveries, newest first
                </caption>

                <thead className="bg-primary-container text-primary
                                  max-lg:sr-only">
                    <tr className="*:px-4 *:py-3 *:font-semibold">
                        <th scope="col">Reference</th>
                        <th scope="col">Client</th>
                        <th scope="col">Pickup</th>
                        <th scope="col">Drop-off</th>
                        <th scope="col">Status</th>
                        <th scope="col">Price (MAD)</th>
                        <th scope="col">Created</th>
                    </tr>
                </thead>

                <tbody className="max-lg:block">
                    {deliveries.map((delivery) => (
                        <DeliveryRow
                            key={delivery.id}
                            delivery={delivery}
                        />
                    ))}
                </tbody>
            </table>
        </div>
    );
}

function DeliveryRow({ delivery }: { delivery: Delivery }) {
    return (
        <tr className="border-t border-border
                       max-lg:grid max-lg:grid-cols-2
                       max-lg:gap-4 max-lg:p-4
                       max-lg:first:border-t-0">
            <th
                scope="row"
                className="font-semibold text-primary
                           max-lg:col-span-2 lg:px-4 lg:py-4"
            >
                {delivery.reference}
            </th>

            <Cell label="Client" title={delivery.clientId}>
                {shortClientId(delivery.clientId)}
            </Cell>

            <Cell label="Pickup">
                {delivery.pickup.address.city}
            </Cell>

            <Cell label="Drop-off">
                {delivery.destination.address.city}
            </Cell>

            <Cell label="Status">
                <DeliveryStatusBadge status={delivery.status} />
            </Cell>

            <Cell label="Price (MAD)">
                {formatAmount(delivery.price)}
            </Cell>

            <Cell label="Created">
                <time dateTime={delivery.createdAt}>
                    {formatInstant(delivery.createdAt)}
                </time>
            </Cell>
        </tr>
    );
}

function Cell({
  label,
  title,
  children,
}: {
  label: string;
  title?: string;
  children: ReactNode;
}) {
    return (
        <td
            title={title}
            className="wrap-anywhere lg:px-4 lg:py-4"
        >
            <span
                aria-hidden="true"
                className="mb-1 block text-xs text-muted lg:hidden"
            >
                {label}
            </span>

            {children}
        </td>
    );
}

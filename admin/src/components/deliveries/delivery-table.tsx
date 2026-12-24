import Link from "next/link";
import type { ReactNode } from "react";

import { ArrowDown, ArrowUp } from "lucide-react";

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

import {
    deliverySearchHref,
    type DeliverySearch,
} from "@/lib/deliveries/search-params";

/*
 * Below the lg breakpoint, the columns no longer fit: each row becomes
 * a block of labelled values instead of scrolling horizontally.
 */
export function DeliveryTable({
  deliveries,
  search,
}: {
  deliveries: Delivery[];
  search: DeliverySearch;
}) {
    const ascending = search.sort === "createdAt,asc";

    return (
        <div className="relative mt-6 overflow-hidden rounded-xl
                        border border-border bg-surface">

            <p className="border-b border-border p-4 text-sm
                          font-semibold text-primary lg:hidden">
                <SortLink search={search} />
            </p>

            {/* Fixed columns: they stay in place on every page. */}
            <table className="w-full text-left text-sm
                              max-lg:block lg:table-fixed">
                <caption className="sr-only">
                    Deliveries, {ascending ? "oldest" : "newest"} first
                </caption>

                <thead className="bg-primary-container text-primary
                                  max-lg:hidden">
                    <tr className="*:px-4 *:py-3 *:font-semibold">
                        <th scope="col" className="w-[20%]">
                            Reference
                        </th>
                        <th scope="col" className="w-[12%]">
                            Client
                        </th>
                        <th scope="col">Pickup</th>
                        <th scope="col">Drop-off</th>
                        <th scope="col" className="w-[14%]">
                            Status
                        </th>
                        <th scope="col" className="w-[13%]">
                            Price (MAD)
                        </th>
                        <th
                            scope="col"
                            className="w-[16%]"
                            aria-sort={
                                ascending ? "ascending" : "descending"
                            }
                        >
                            <SortLink search={search} />
                        </th>
                    </tr>
                </thead>

                <tbody className="max-lg:block">
                    {deliveries.map((delivery) => (
                        <DeliveryRow
                            key={delivery.id}
                            delivery={delivery}
                            search={search}
                        />
                    ))}
                </tbody>
            </table>
        </div>
    );
}

function SortLink({ search }: { search: DeliverySearch }) {
    const ascending = search.sort === "createdAt,asc";
    const Icon = ascending ? ArrowUp : ArrowDown;

    return (
        <Link
            href={deliverySearchHref(search, {
                sort: ascending ? "createdAt,desc" : "createdAt,asc",
            })}
            className="inline-flex items-center gap-1"
        >
            Created

            <Icon size={16} strokeWidth={2} aria-hidden="true" />

            <span className="sr-only">
                , show {ascending ? "newest" : "oldest"} first
            </span>
        </Link>
    );
}

function DeliveryRow({
  delivery,
  search,
}: {
  delivery: Delivery;
  search: DeliverySearch;
}) {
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

            <Cell label="Client">
                <Link
                    href={deliverySearchHref(
                        search,
                        { clientId: delivery.clientId }
                    )}
                    className="hover:underline"
                >
                    <span className="sr-only">
                        Show the deliveries of client{" "}
                    </span>

                    {shortClientId(delivery.clientId)}
                </Link>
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
  children,
}: {
  label: string;
  children: ReactNode;
}) {
    return (
        <td className="wrap-anywhere lg:px-4 lg:py-4">
            <span
                className="mb-1 block text-xs text-muted lg:hidden"
            >
                {label}
            </span>

            {children}
        </td>
    );
}

import Link from "next/link";

import { ArrowDown, ArrowUp, Eye } from "lucide-react";

import type {
    Delivery,
} from "@/lib/api/deliveries";

import {
    DeliveryStatusBadge,
} from "@/components/deliveries/delivery-status-badge";

import {
    TableCell,
} from "@/components/ui/table-cell";

import {
    formatAmount,
    shortClientId,
} from "@/lib/deliveries/format";

import { formatInstant } from "@/lib/format-instant";

import {
    deliverySearchHref,
    openDeliveryHref,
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
                    <tr className="*:px-3 *:py-3 *:font-semibold
                                   xl:*:px-4">
                        <th scope="col" className="w-[15%]">
                            Reference
                        </th>
                        <th scope="col" className="w-[11%]">
                            Client
                        </th>
                        <th scope="col">Pickup</th>
                        <th scope="col">Drop-off</th>
                        <th scope="col" className="w-[12%]">Driver</th>
                        <th scope="col" className="w-[13%]">
                            Status
                        </th>
                        <th scope="col" className="w-[10%]">
                            Price (MAD)
                        </th>
                        <th
                            scope="col"
                            className="w-[12%]"
                            aria-sort={
                                ascending ? "ascending" : "descending"
                            }
                        >
                            <SortLink search={search} />
                        </th>
                        <th scope="col" className="w-[5%]">
                            <span className="sr-only">Details</span>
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
                           max-lg:col-span-2 lg:px-3 lg:py-4
                           xl:px-4"
            >
                {delivery.reference}
            </th>

            <TableCell label="Client">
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
            </TableCell>

            <TableCell label="Pickup">
                {delivery.pickup.address.city}
            </TableCell>

            <TableCell label="Drop-off">
                {delivery.destination.address.city}
            </TableCell>

            <TableCell label="Driver">
                {delivery.driver?.name ??
                    (delivery.assignment ? "Assigned" : "—")}
            </TableCell>

            <TableCell label="Status">
                <DeliveryStatusBadge delivery={delivery} stacked />
            </TableCell>

            <TableCell label="Price (MAD)">
                {formatAmount(delivery.price)}
            </TableCell>

            <TableCell label="Created">
                <time dateTime={delivery.createdAt}>
                    {formatInstant(delivery.createdAt)}
                </time>
            </TableCell>

            <td className="max-lg:col-span-2 lg:px-3 lg:py-4
                           xl:px-4">
                <Link
                    href={openDeliveryHref(search, delivery.id)}
                    scroll={false}
                    className="-m-2.5 inline-flex size-10 items-center align-middle
                               justify-center rounded-full
                               text-primary
                               hover:bg-primary-container"
                >
                    <Eye
                        size={20}
                        strokeWidth={2}
                        aria-hidden="true"
                    />

                    <span className="sr-only">
                        View {delivery.reference}
                    </span>
                </Link>
            </td>
        </tr>
    );
}

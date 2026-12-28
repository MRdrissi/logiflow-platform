import Link from "next/link";
import { Suspense } from "react";

import { Package } from "lucide-react";

import {
    DeliveryDetails,
} from "@/components/deliveries/delivery-details";

import {
    DeliveryPagination,
} from "@/components/deliveries/delivery-pagination";

import {
    DeliveryPanel,
} from "@/components/deliveries/delivery-panel";

import {
    DeliveryTable,
} from "@/components/deliveries/delivery-table";

import {
    DeliveryToolbar,
} from "@/components/deliveries/delivery-toolbar";

import {
    ErrorState,
} from "@/components/ui/error-state";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import type {
    DeliveryPage,
} from "@/lib/api/deliveries";

import {
    getDelivery,
    getDeliveryHistory,
    listDeliveries,
} from "@/lib/api/delivery-queries";

import {
    failureMessages,
} from "@/lib/api/failure-messages";

import {
    loadOrFailure,
} from "@/lib/api/load-or-failure";

import {
    requireAdminSession,
} from "@/lib/auth/session";

import {
    DELIVERIES_PAGE,
    deliverySearchEntries,
    deliverySearchHref,
    hasFilters,
    parseDeliverySearch,
    parseOpenDelivery,
    toDeliveryFilters,
    type DeliverySearch,
    type PageSearchParams,
} from "@/lib/deliveries/search-params";

type DeliveriesProps = {
    searchParams: Promise<PageSearchParams>;
};

async function DeliveryList({
  search,
}: {
  search: DeliverySearch;
}) {
    const result = await loadOrFailure(
        listDeliveries(toDeliveryFilters(search))
    );

    if (typeof result === "string") {
        return (
            <ErrorState
                title="Unable to load deliveries"
                message={failureMessages[result]}
                retryPath={DELIVERIES_PAGE}
                retryParams={deliverySearchEntries(search)}
            />
        );
    }

    if (result.content.length === 0) {
        return (
            <div className="mt-12 flex flex-col
                            items-center text-center">

                <Package
                    size={64}
                    strokeWidth={2}
                    className="text-primary"
                    aria-hidden="true"
                />

                <p className="mt-4 text-muted">
                    {emptyMessage(result, search)}
                </p>

                {result.totalElements > 0 && (
                    <Link
                        href={deliverySearchHref(search)}
                        className="outlined-button mt-6"
                    >
                        Go to first page
                    </Link>
                )}
            </div>
        );
    }

    return (
        <>
            <DeliveryTable
                deliveries={result.content}
                search={search}
            />

            <DeliveryPagination result={result} search={search} />
        </>
    );
}

async function OpenDelivery({
  id,
  search,
}: {
  id: string;
  search: DeliverySearch;
}) {
    const [delivery, history] = await Promise.all([
        loadOrFailure(getDelivery(id)),
        loadOrFailure(getDeliveryHistory(id)),
    ]);

    return typeof delivery === "string" ? (
        <div className="px-6 pt-12">
            <ErrorState
                title="Unable to load this delivery"
                message={failureMessages[delivery]}
                retryPath={DELIVERIES_PAGE}
                retryParams={[
                    ...deliverySearchEntries(search),
                    ["delivery", id],
                ]}
            />
        </div>
    ) : (
        <DeliveryDetails delivery={delivery} history={history} />
    );
}

function emptyMessage(
    result: DeliveryPage,
    search: DeliverySearch
): string {
    if (result.totalElements > 0) {
        return "This page has no deliveries.";
    }

    return hasFilters(search)
        ? "No deliveries match your filters."
        : "No deliveries yet.";
}

async function DeliveriesContent({
  searchParams,
}: DeliveriesProps) {
    await requireAdminSession();

    const params = await searchParams;
    const search = parseDeliverySearch(params);
    const openDelivery = parseOpenDelivery(params);

    return (
        <section data-full-width>
            <h1 className="page-title">
                Deliveries
            </h1>

            <DeliveryToolbar search={search} />

            {/*
              * The key shows the loading state for new criteria, except
              * the text: the list must not blink while typing.
              */}
            <Suspense
                key={JSON.stringify({ ...search, search: "" })}
                fallback={
                    <LoadingState message="Loading deliveries..." />
                }
            >
                <DeliveryList search={search} />
            </Suspense>

            {openDelivery && (
                <DeliveryPanel
                    key={openDelivery}
                    closeHref={deliverySearchHref(
                        search,
                        { page: search.page }
                    )}
                >
                    <Suspense
                        fallback={
                            <LoadingState
                                message="Loading delivery..."
                            />
                        }
                    >
                        <OpenDelivery
                            id={openDelivery}
                            search={search}
                        />
                    </Suspense>
                </DeliveryPanel>
            )}
        </section>
    );
}

export default function DeliveriesPage({
  searchParams,
}: DeliveriesProps) {
    return (
        <Suspense fallback={<LoadingState />}>
            <DeliveriesContent searchParams={searchParams} />
        </Suspense>
    );
}

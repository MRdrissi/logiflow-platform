import { Suspense } from "react";

import { Package } from "lucide-react";

import {
    DeliveryDetails,
} from "@/components/deliveries/delivery-details";

import {
    DeliveryTable,
} from "@/components/deliveries/delivery-table";

import {
    DeliveryToolbar,
} from "@/components/deliveries/delivery-toolbar";

import {
    Pagination,
} from "@/components/search/pagination";

import {
    EmptyState,
} from "@/components/ui/empty-state";

import {
    ErrorState,
} from "@/components/ui/error-state";

import {
    LoadingState,
} from "@/components/ui/loading-state";

import { SidePanel } from "@/components/ui/side-panel";

import type {
    DeliveryPage,
} from "@/lib/api/deliveries";

import {
    getDelivery,
    getDeliveryHistory,
    listDeliveries,
} from "@/lib/api/delivery-queries";

import {
    getDriverRoute,
    listDeliveryIncidents,
    listDrivers,
} from "@/lib/api/driver-queries";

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
} from "@/lib/deliveries/search-params";

import type {
    PageSearchParams,
} from "@/lib/search/list-url";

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
            <EmptyState
                icon={Package}
                message={emptyMessage(result, search)}
                firstPageHref={result.totalElements > 0
                    ? deliverySearchHref(search)
                    : undefined}
            />
        );
    }

    return (
        <>
            <DeliveryTable
                deliveries={result.content}
                search={search}
            />

            <Pagination
                result={result}
                items="deliveries"
                path={DELIVERIES_PAGE}
                entries={deliverySearchEntries(search)}
                href={changes => deliverySearchHref(search, changes)}
            />
        </>
    );
}

async function Toolbar({ search }: { search: DeliverySearch }) {
    // 100 is the largest page of the API.
    const result = await loadOrFailure(listDrivers({ size: 100 }));

    return (
        <DeliveryToolbar
            search={search}
            drivers={typeof result === "string"
                ? undefined
                : result.content.map(({ id, firstName, lastName }) => ({
                    id,
                    name: `${firstName} ${lastName}`,
                }))}
        />
    );
}

async function OpenDelivery({
  id,
  search,
}: {
  id: string;
  search: DeliverySearch;
}) {
    const [delivery, history, incidents] = await Promise.all([
        loadOrFailure(getDelivery(id)),
        loadOrFailure(getDeliveryHistory(id)),
        loadOrFailure(listDeliveryIncidents(id)),
    ]);

    const route = typeof delivery !== "string" && delivery.assignment
        ? await loadOrFailure(
            getDriverRoute(delivery.assignment.routeId)
        )
        : undefined;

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
        <DeliveryDetails
            delivery={delivery}
            route={route}
            history={history}
            incidents={incidents}
        />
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

            {/* The search stays usable while the drivers are loading. */}
            <Suspense
                fallback={
                    <DeliveryToolbar search={search} drivers={[]} />
                }
            >
                <Toolbar search={search} />
            </Suspense>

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
                <SidePanel
                    key={openDelivery}
                    label="Delivery details"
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
                </SidePanel>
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

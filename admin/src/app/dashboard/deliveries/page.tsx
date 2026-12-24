import Link from "next/link";
import { Suspense } from "react";
import { unstable_rethrow } from "next/navigation";

import { Package } from "lucide-react";

import {
    DeliveryPagination,
} from "@/components/deliveries/delivery-pagination";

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
    listDeliveries,
} from "@/lib/api/delivery-queries";

import {
    failureMessages,
} from "@/lib/api/failure-messages";

import {
    GatewayError,
    type GatewayFailure,
} from "@/lib/api/gateway-client";

import {
    requireAdminSession,
} from "@/lib/auth/session";

import {
    DELIVERIES_PAGE,
    deliverySearchEntries,
    deliverySearchHref,
    hasFilters,
    parseDeliverySearch,
    toDeliveryFilters,
    type DeliverySearch,
    type PageSearchParams,
} from "@/lib/deliveries/search-params";

type DeliveriesProps = {
    searchParams: Promise<PageSearchParams>;
};

async function loadDeliveries(
    search: DeliverySearch
): Promise<DeliveryPage | GatewayFailure> {
    try {
        return await listDeliveries(toDeliveryFilters(search));

    } catch (error) {
        // Let Next.js handle redirects to the sign-in page.
        unstable_rethrow(error);

        if (error instanceof GatewayError) {
            return error.failure;
        }

        console.error("Unable to load the deliveries:", error);

        return "unavailable";
    }
}

async function DeliveryList({
  search,
}: {
  search: DeliverySearch;
}) {
    const result = await loadDeliveries(search);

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

    const search = parseDeliverySearch(await searchParams);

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

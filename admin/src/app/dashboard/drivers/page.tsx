import { Suspense } from "react";

import { Truck } from "lucide-react";

import {
    DriverHeading,
} from "@/components/drivers/driver-heading";

import {
    DriverTable,
} from "@/components/drivers/driver-table";

import {
    DriverToolbar,
} from "@/components/drivers/driver-toolbar";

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

import {
    listDepots,
    listDrivers,
} from "@/lib/api/driver-queries";

import type {
    DriverPage,
} from "@/lib/api/drivers";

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
    DRIVERS_PAGE,
    driverSearchEntries,
    driverSearchHref,
    hasFilters,
    parseDriverSearch,
    toDriverFilters,
    type DriverSearch,
} from "@/lib/drivers/search-params";

import type {
    PageSearchParams,
} from "@/lib/search/list-url";

type DriversProps = {
    searchParams: Promise<PageSearchParams>;
};

async function DriverList({ search }: { search: DriverSearch }) {
    const result = await loadOrFailure(
        listDrivers(toDriverFilters(search))
    );

    if (typeof result === "string") {
        return (
            <ErrorState
                title="Unable to load drivers"
                message={failureMessages[result]}
                retryPath={DRIVERS_PAGE}
                retryParams={driverSearchEntries(search)}
            />
        );
    }

    if (result.content.length === 0) {
        return (
            <EmptyState
                icon={Truck}
                message={emptyMessage(result, search)}
                firstPageHref={result.totalElements > 0
                    ? driverSearchHref(search)
                    : undefined}
            />
        );
    }

    return (
        <>
            <DriverTable drivers={result.content} />

            <Pagination
                result={result}
                items="drivers"
                path={DRIVERS_PAGE}
                entries={driverSearchEntries(search)}
                href={changes => driverSearchHref(search, changes)}
            />
        </>
    );
}

async function Heading() {
    const depots = await loadOrFailure(listDepots());

    return (
        <DriverHeading
            depots={typeof depots === "string"
                ? failureMessages[depots]
                : depots}
        />
    );
}

function emptyMessage(
    result: DriverPage,
    search: DriverSearch
): string {
    if (result.totalElements > 0) {
        return "This page has no drivers.";
    }

    return hasFilters(search)
        ? "No drivers match your filters."
        : "No drivers yet.";
}

async function DriversContent({ searchParams }: DriversProps) {
    await requireAdminSession();

    const search = parseDriverSearch(await searchParams);

    return (
        <section data-full-width>
            <Suspense
                fallback={<h1 className="page-title">Drivers</h1>}
            >
                <Heading />
            </Suspense>

            <DriverToolbar search={search} />

            {/*
              * The key shows the loading state for new criteria, except
              * the text: the list must not blink while typing.
              */}
            <Suspense
                key={JSON.stringify({ ...search, search: "" })}
                fallback={
                    <LoadingState message="Loading drivers..." />
                }
            >
                <DriverList search={search} />
            </Suspense>
        </section>
    );
}

export default function DriversPage({ searchParams }: DriversProps) {
    return (
        <Suspense fallback={<LoadingState />}>
            <DriversContent searchParams={searchParams} />
        </Suspense>
    );
}

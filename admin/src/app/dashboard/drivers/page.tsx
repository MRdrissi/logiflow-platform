import { Suspense } from "react";

import { Truck } from "lucide-react";

import {
    DriverDetails,
} from "@/components/drivers/driver-details";

import {
    DriverEditor,
    type EditorContent,
} from "@/components/drivers/driver-editor";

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

import { NoticeProvider } from "@/components/ui/notice";
import { SidePanel } from "@/components/ui/side-panel";

import {
    getDriver,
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
    editDriverHref,
    hasFilters,
    parseDriverSearch,
    parseEditedDriver,
    parseOpenDriver,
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
            <DriverTable drivers={result.content} search={search} />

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

async function OpenDriver({
  id,
  search,
}: {
  id: string;
  search: DriverSearch;
}) {
    const driver = await loadOrFailure(getDriver(id));

    return typeof driver === "string" ? (
        <div className="px-6 pt-12">
            <ErrorState
                title="Unable to load this driver"
                message={failureMessages[driver]}
                retryPath={DRIVERS_PAGE}
                retryParams={[
                    ...driverSearchEntries(search),
                    ["driver", id],
                ]}
            />
        </div>
    ) : (
        <DriverDetails
            driver={driver}
            editHref={editDriverHref(search, id)}
        />
    );
}

async function Editor({
  id,
  search,
}: {
  id: string;
  search: DriverSearch;
}) {
    return (
        <DriverEditor
            content={await loadEditorContent(id)}
            closeHref={driverSearchHref(search, { page: search.page })}
        />
    );
}

async function loadEditorContent(id: string): Promise<EditorContent> {
    const [driver, depots] = await Promise.all([
        loadOrFailure(getDriver(id)),
        loadOrFailure(listDepots()),
    ]);

    if (typeof driver === "string") {
        return failureMessages[driver];
    }

    if (typeof depots === "string") {
        return failureMessages[depots];
    }

    return driver.availability === "BUSY"
        ? failureMessages["driver-busy"]
        : { driver, depots };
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

    const params = await searchParams;
    const search = parseDriverSearch(params);
    const editedDriver = parseEditedDriver(params);
    const openDriver = parseOpenDriver(params);

    return (
        <section data-full-width>
            <NoticeProvider>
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

                {editedDriver && (
                    <Suspense key={editedDriver} fallback={null}>
                        <Editor id={editedDriver} search={search} />
                    </Suspense>
                )}

                {openDriver && !editedDriver && (
                    <SidePanel
                        key={openDriver}
                        label="Driver details"
                        closeHref={driverSearchHref(
                            search,
                            { page: search.page }
                        )}
                    >
                        {/* The page cannot show notices over a panel. */}
                        <NoticeProvider>
                            <Suspense
                                fallback={
                                    <LoadingState
                                        message="Loading driver..."
                                    />
                                }
                            >
                                <OpenDriver
                                    id={openDriver}
                                    search={search}
                                />
                            </Suspense>
                        </NoticeProvider>
                    </SidePanel>
                )}
            </NoticeProvider>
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

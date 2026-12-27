import type {
    AccountStatus,
    Availability,
    DriverFilters,
} from "@/lib/api/drivers";

import {
    firstValue,
    listHref,
    pagingEntries,
    parsePaging,
    type PageSearchParams,
    type SearchEntry,
} from "../search/list-url.ts";

/*
 * The page URL holds the search criteria, with the parameter names of the
 * API. The vehicle type is left out while CAR is the only one.
 */

export const DRIVERS_PAGE = "/dashboard/drivers";

// Records, so that TypeScript requires every value.
const STATUSES: Record<AccountStatus, true> = {
    PENDING: true,
    SENT: true,
    ACTIVE: true,
    SUSPENDED: true,
};

const AVAILABILITIES: Record<Availability, true> = {
    AVAILABLE: true,
    BUSY: true,
    OFFLINE: true,
};

export const SEARCHABLE_ACCOUNT_STATUSES =
    Object.keys(STATUSES) as AccountStatus[];

export const SEARCHABLE_AVAILABILITIES =
    Object.keys(AVAILABILITIES) as Availability[];

/**
 * An empty value means that the criterion is not used.
 * The page starts from 0, as in the API.
 */
export type DriverSearch = {
    search: string;
    accountStatus: AccountStatus | "";
    availability: Availability | "";
    page: number;
    size: number;
};

/** Replaces invalid values with their default: anyone can edit the URL. */
export function parseDriverSearch(
    params: PageSearchParams
): DriverSearch {
    const accountStatus = firstValue(params.accountStatus);
    const availability = firstValue(params.availability);

    return {
        search: firstValue(params.search),
        accountStatus: SEARCHABLE_ACCOUNT_STATUSES.find(
            status => status === accountStatus
        ) ?? "",
        availability: SEARCHABLE_AVAILABILITIES.find(
            value => value === availability
        ) ?? "",
        ...parsePaging(params),
    };
}

export function toDriverFilters(search: DriverSearch): DriverFilters {
    return {
        search: search.search || undefined,
        accountStatus: search.accountStatus || undefined,
        availability: search.availability || undefined,
        page: search.page,
        size: search.size,
    };
}

/** Lists the URL parameters, without the default values. */
export function driverSearchEntries(
    search: DriverSearch
): SearchEntry[] {
    const entries: SearchEntry[] = [
        ["search", search.search],
        ["accountStatus", search.accountStatus],
        ["availability", search.availability],
        ...pagingEntries(search),
    ];

    return entries.filter(([, value]) => value !== "");
}

/** Any change returns to the first page, unless it sets the page. */
export function driverSearchHref(
    search: DriverSearch,
    changes: Partial<DriverSearch> = {}
): string {
    return listHref(
        DRIVERS_PAGE,
        driverSearchEntries({ ...search, page: 0, ...changes })
    );
}

/** The driver opened in the side panel, not validated. */
export function parseOpenDriver(params: PageSearchParams): string {
    return firstValue(params.driver);
}

/** Opens the side panel over the list, with the same criteria. */
export function openDriverHref(
    search: DriverSearch,
    id: string
): string {
    return listHref(DRIVERS_PAGE, [
        ...driverSearchEntries(search),
        ["driver", id],
    ]);
}

/** The driver opened in the form, not validated. */
export function parseEditedDriver(params: PageSearchParams): string {
    return firstValue(params.edit);
}

/** Opens the form over the list, with the same criteria and page. */
export function editDriverHref(
    search: DriverSearch,
    id: string
): string {
    return listHref(DRIVERS_PAGE, [
        ...driverSearchEntries(search),
        ["edit", id],
    ]);
}

/** Keeps the search text and the page size. */
export function clearFiltersHref(search: DriverSearch): string {
    return driverSearchHref(search, {
        accountStatus: "",
        availability: "",
    });
}

export function hasFilters(search: DriverSearch): boolean {
    return search.search !== "" || countAdvancedFilters(search) > 0;
}

/** Counts everything that clearFiltersHref removes. */
export function countAdvancedFilters(search: DriverSearch): number {
    return [search.accountStatus, search.availability]
        .filter(Boolean).length;
}

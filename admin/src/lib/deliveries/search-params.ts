import type {
    DeliveryFilters,
    DeliverySort,
    DeliveryStatus,
} from "@/lib/api/deliveries";

/*
 * The page URL holds the search criteria, with the parameter names of the
 * API. Two values are converted for the API: dates are local days
 * (YYYY-MM-DD) instead of UTC instants, and pages start from 1.
 */

export const DELIVERIES_PAGE = "/dashboard/deliveries";

export const PAGE_SIZES = [6, 12, 18];

const DEFAULT_SIZE = 6;
const DEFAULT_SORT: DeliverySort = "createdAt,desc";

const DAY_MS = 24 * 60 * 60 * 1000;

// A record, so that TypeScript requires every status.
const STATUSES: Record<DeliveryStatus, true> = {
    REQUESTED: true,
    CANCELLED: true,
};

export const SEARCHABLE_STATUSES =
    Object.keys(STATUSES) as DeliveryStatus[];

export type PageSearchParams = Record<
    string,
    string | string[] | undefined
>;

/**
 * An empty value means that the criterion is not used.
 * The page starts from 0, as in the API.
 */
export type DeliverySearch = {
    search: string;
    statuses: DeliveryStatus[];
    createdFrom: string;
    createdTo: string;
    clientId: string;
    page: number;
    size: number;
    sort: DeliverySort;
};

/** Replaces invalid values with their default: anyone can edit the URL. */
export function parseDeliverySearch(
    params: PageSearchParams
): DeliverySearch {
    const statuses = [params.statuses ?? []].flat();
    const page = first(params.page);
    const pageNumber = /^\d{1,6}$/.test(page) ? Number(page) : 1;
    const size = Number(first(params.size));

    return {
        search: first(params.search),
        statuses: SEARCHABLE_STATUSES.filter(
            status => statuses.includes(status)
        ),
        createdFrom: parseDay(first(params.createdFrom)),
        createdTo: parseDay(first(params.createdTo)),
        clientId: first(params.clientId),
        page: Math.max(pageNumber - 1, 0),
        size: PAGE_SIZES.includes(size) ? size : DEFAULT_SIZE,
        sort: first(params.sort) === "createdAt,asc"
            ? "createdAt,asc"
            : DEFAULT_SORT,
    };
}

export function toDeliveryFilters(
    search: DeliverySearch
): DeliveryFilters {
    return {
        search: search.search || undefined,
        statuses: search.statuses,
        createdFrom: search.createdFrom
            ? new Date(startOfDay(search.createdFrom)).toISOString()
            : undefined,
        createdTo: search.createdTo
            ? endOfDay(search.createdTo)
            : undefined,
        clientId: search.clientId || undefined,
        page: search.page,
        size: search.size,
        sort: search.sort,
    };
}

/** Lists the URL parameters, without the default values. */
export function deliverySearchEntries(
    search: DeliverySearch
): [string, string][] {
    const entries: [string, string][] = [
        ["search", search.search],
        ...search.statuses.map(
            (status): [string, string] => ["statuses", status]
        ),
        ["createdFrom", search.createdFrom],
        ["createdTo", search.createdTo],
        ["clientId", search.clientId],
        ["page", search.page === 0 ? "" : String(search.page + 1)],
        [
            "size",
            search.size === DEFAULT_SIZE ? "" : String(search.size),
        ],
        ["sort", search.sort === DEFAULT_SORT ? "" : search.sort],
    ];

    return entries.filter(([, value]) => value !== "");
}

/** Any change returns to the first page, unless it sets the page. */
export function deliverySearchHref(
    search: DeliverySearch,
    changes: Partial<DeliverySearch> = {}
): string {
    const query = new URLSearchParams(
        deliverySearchEntries({ ...search, page: 0, ...changes })
    ).toString();

    return query ? `${DELIVERIES_PAGE}?${query}` : DELIVERIES_PAGE;
}

/** The delivery opened in the side panel, not validated. */
export function parseOpenDelivery(params: PageSearchParams): string {
    return first(params.delivery);
}

/** Opens a delivery over the list, with the same criteria and page. */
export function openDeliveryHref(
    search: DeliverySearch,
    id: string
): string {
    const query = new URLSearchParams([
        ...deliverySearchEntries(search),
        ["delivery", id],
    ]);

    return `${DELIVERIES_PAGE}?${query}`;
}

/** Keeps the search text, the page size and the sort order. */
export function clearFiltersHref(search: DeliverySearch): string {
    return deliverySearchHref(search, {
        statuses: [],
        createdFrom: "",
        createdTo: "",
        clientId: "",
    });
}

export function hasFilters(search: DeliverySearch): boolean {
    return search.search !== "" || countAdvancedFilters(search) > 0;
}

/** Counts everything that clearFiltersHref removes. */
export function countAdvancedFilters(
    search: DeliverySearch
): number {
    return [
        search.statuses.length > 0,
        search.createdFrom !== "",
        search.createdTo !== "",
        search.clientId !== "",
    ].filter(Boolean).length;
}

function first(value: string | string[] | undefined): string {
    return (Array.isArray(value) ? value[0] : value)?.trim() ?? "";
}

function parseDay(value: string): string {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) {
        return "";
    }

    const time = Date.parse(`${value}T00:00:00Z`);

    // The second check rejects days such as 30 February.
    return !Number.isNaN(time) &&
        new Date(time).toISOString().startsWith(value)
        ? value
        : "";
}

const OFFSET_FORMAT = new Intl.DateTimeFormat("en-US", {
    timeZone: "Africa/Casablanca",
    timeZoneName: "longOffset",
});

/** Morocco changes its offset during Ramadan: never assume UTC+1. */
function offsetAt(time: number): number {
    const name = OFFSET_FORMAT
        .formatToParts(time)
        .find(part => part.type === "timeZoneName")?.value ?? "";

    const match = /([+-])(\d{2}):(\d{2})/.exec(name);

    if (!match) {
        return 0;
    }

    const minutes = Number(match[2]) * 60 + Number(match[3]);

    return (match[1] === "-" ? -minutes : minutes) * 60 * 1000;
}

function startOfDay(day: string): number {
    const utcMidnight = Date.parse(`${day}T00:00:00Z`);
    const estimate = utcMidnight - offsetAt(utcMidnight);

    return utcMidnight - offsetAt(estimate);
}

/** The API includes this instant: use the last nanosecond of the day. */
function endOfDay(day: string): string {
    const nextDay = new Date(
        Date.parse(`${day}T00:00:00Z`) + DAY_MS
    ).toISOString().slice(0, 10);

    return new Date(startOfDay(nextDay) - 1)
        .toISOString()
        .replace(".999Z", ".999999999Z");
}

import type {
    DeliveryAlert,
    DeliveryFilters,
    DeliverySort,
    DeliveryStatus,
} from "@/lib/api/deliveries";

import { isUuid } from "../api/parsing.ts";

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
 * API. Dates are local days (YYYY-MM-DD) in the URL, and UTC instants in
 * the API.
 */

export const DELIVERIES_PAGE = "/dashboard/deliveries";

const DEFAULT_SORT: DeliverySort = "createdAt,desc";

const DAY_MS = 24 * 60 * 60 * 1000;

// A record, so that TypeScript requires every status.
const STATUSES: Record<DeliveryStatus, true> = {
    REQUESTED: true,
    SCHEDULED: true,
    PICKING_UP: true,
    IN_TRANSIT: true,
    DELIVERED: true,
    FAILED: true,
    CANCELLED: true,
};

export const SEARCHABLE_STATUSES =
    Object.keys(STATUSES) as DeliveryStatus[];

const ALERTS: Record<DeliveryAlert, true> = {
    INTERRUPTED: true,
    ABSENCE: true,
    DELAYED: true,
    RETURN: true,
};

export const SEARCHABLE_ALERTS =
    Object.keys(ALERTS) as DeliveryAlert[];

/** One alert, or ALL for the deliveries that have any alert. */
export type AlertFilter = DeliveryAlert | "ALL";

export const ALERT_FILTERS: AlertFilter[] = ["ALL", ...SEARCHABLE_ALERTS];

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
    driverId: string;
    alert: AlertFilter | "";
    page: number;
    size: number;
    sort: DeliverySort;
};

/** Replaces invalid values with their default: anyone can edit the URL. */
export function parseDeliverySearch(
    params: PageSearchParams
): DeliverySearch {
    const statuses = [params.statuses ?? []].flat();
    const driverId = firstValue(params.driverId);

    return {
        search: firstValue(params.search),
        statuses: SEARCHABLE_STATUSES.filter(
            status => statuses.includes(status)
        ),
        createdFrom: parseDay(firstValue(params.createdFrom)),
        createdTo: parseDay(firstValue(params.createdTo)),
        clientId: firstValue(params.clientId),
        driverId: isUuid(driverId) ? driverId : "",
        alert: ALERT_FILTERS.find(
            alert => alert === firstValue(params.alerts)
        ) ?? "",
        ...parsePaging(params),
        sort: firstValue(params.sort) === "createdAt,asc"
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
        driverId: search.driverId || undefined,
        alerts: toAlerts(search.alert),
        page: search.page,
        size: search.size,
        sort: search.sort,
    };
}

/** ALL belongs to the page: the API expects the name of each alert. */
function toAlerts(alert: DeliverySearch["alert"]): DeliveryAlert[] {
    if (alert === "ALL") {
        return SEARCHABLE_ALERTS;
    }

    return alert === "" ? [] : [alert];
}

/** Lists the URL parameters, without the default values. */
export function deliverySearchEntries(
    search: DeliverySearch
): SearchEntry[] {
    const entries: SearchEntry[] = [
        ["search", search.search],
        ...search.statuses.map(
            (status): SearchEntry => ["statuses", status]
        ),
        ["createdFrom", search.createdFrom],
        ["createdTo", search.createdTo],
        ["clientId", search.clientId],
        ["driverId", search.driverId],
        ["alerts", search.alert],
        ...pagingEntries(search),
        ["sort", search.sort === DEFAULT_SORT ? "" : search.sort],
    ];

    return entries.filter(([, value]) => value !== "");
}

/** Any change returns to the first page, unless it sets the page. */
export function deliverySearchHref(
    search: DeliverySearch,
    changes: Partial<DeliverySearch> = {}
): string {
    return listHref(
        DELIVERIES_PAGE,
        deliverySearchEntries({ ...search, page: 0, ...changes })
    );
}

/** The delivery opened in the side panel, not validated. */
export function parseOpenDelivery(params: PageSearchParams): string {
    return firstValue(params.delivery);
}

/** Opens a delivery over the list, with the same criteria and page. */
export function openDeliveryHref(
    search: DeliverySearch,
    id: string
): string {
    return listHref(DELIVERIES_PAGE, [
        ...deliverySearchEntries(search),
        ["delivery", id],
    ]);
}

/** Keeps the search text, the page size and the sort order. */
export function clearFiltersHref(search: DeliverySearch): string {
    return deliverySearchHref(search, {
        statuses: [],
        createdFrom: "",
        createdTo: "",
        clientId: "",
        driverId: "",
        alert: "",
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
        search.driverId !== "",
        search.alert !== "",
    ].filter(Boolean).length;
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

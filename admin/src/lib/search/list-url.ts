/*
 * The URL of a list page holds its criteria. Pages start from 1 in the URL,
 * but from 0 in the API.
 */

export const PAGE_SIZES = [6, 12, 18];

const DEFAULT_SIZE = 6;

export type PageSearchParams = Record<
    string,
    string | string[] | undefined
>;

export type SearchEntry = [name: string, value: string];

export type Paging = {
    page: number;
    size: number;
};

/** Replaces invalid values with their default: anyone can edit the URL. */
export function parsePaging(params: PageSearchParams): Paging {
    const page = firstValue(params.page);
    const pageNumber = /^\d{1,6}$/.test(page) ? Number(page) : 1;
    const size = Number(firstValue(params.size));

    return {
        page: Math.max(pageNumber - 1, 0),
        size: PAGE_SIZES.includes(size) ? size : DEFAULT_SIZE,
    };
}

/** An empty value means the default, which the URL leaves out. */
export function pagingEntries({ page, size }: Paging): SearchEntry[] {
    return [
        ["page", page === 0 ? "" : String(page + 1)],
        ["size", size === DEFAULT_SIZE ? "" : String(size)],
    ];
}

export function listHref(
    path: string,
    entries: SearchEntry[]
): string {
    const query = new URLSearchParams(
        entries.filter(([, value]) => value !== "")
    ).toString();

    return query ? `${path}?${query}` : path;
}

export function firstValue(
    value: string | string[] | undefined
): string {
    return (Array.isArray(value) ? value[0] : value)?.trim() ?? "";
}

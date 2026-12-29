/*
 * Checks shared by the parsers of API responses.
 *
 * Imported with a relative path and its extension, because the unit tests
 * run these files directly with Node.js.
 */

export type Page<T> = {
    content: T[];
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
};

const UUID_PATTERN =
    /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;

export function parsePage<T>(
    body: unknown,
    parse: (item: unknown) => T | null
): Page<T> | null {
    const { content, page, size, totalElements, totalPages } =
        asRecord(body);

    const items = parseList(content, parse);

    if (
        !items ||
        !isNumber(page) ||
        !isNumber(size) ||
        !isNumber(totalElements) ||
        !isNumber(totalPages)
    ) {
        return null;
    }

    return { content: items, page, size, totalElements, totalPages };
}

/** Rejects the whole list when one item is invalid. */
export function parseList<T>(
    body: unknown,
    parse: (item: unknown) => T | null
): T[] | null {
    if (!Array.isArray(body)) {
        return null;
    }

    const items: T[] = [];

    for (const value of body) {
        const item = parse(value);

        if (item === null) {
            return null;
        }

        items.push(item);
    }

    return items;
}

/** Any other value becomes an empty record, whose fields are then rejected. */
export function asRecord(value: unknown): Record<string, unknown> {
    return typeof value === "object" && value !== null
        ? value as Record<string, unknown>
        : {};
}

export function isUuid(value: string): boolean {
    return UUID_PATTERN.test(value);
}

export function isString(value: unknown): value is string {
    return typeof value === "string";
}

export function isStringOrNull(
    value: unknown
): value is string | null {
    return value === null || isString(value);
}

export function isNumber(value: unknown): value is number {
    return typeof value === "number";
}

export function isInstant(value: unknown): value is string {
    return isString(value) && !Number.isNaN(Date.parse(value));
}

export function isOneOf<T extends string>(
    values: readonly T[],
    value: unknown
): value is T {
    return values.some(candidate => candidate === value);
}

import Form from "next/form";
import Link from "next/link";

import {
    ChevronLeft,
    ChevronRight,
    type LucideIcon,
} from "lucide-react";

import {
    SearchFields,
} from "@/components/search/search-fields";

import type { Page } from "@/lib/api/parsing";

import {
    PAGE_SIZES,
    type Paging,
    type SearchEntry,
} from "@/lib/search/list-url";

/** Builds a link with the same criteria. A new size opens page 1. */
type PagingHref = (changes: Partial<Paging>) => string;

const ITEM_STYLE =
    "flex min-h-10 min-w-10 items-center justify-center " +
    "rounded-xl px-2 font-medium";

const LINK_STYLE =
    `${ITEM_STYLE} text-muted hover:bg-primary-container`;

const SELECTED_STYLE =
    `${ITEM_STYLE} bg-primary-container text-primary`;

export function Pagination({
  result,
  items,
  path,
  entries,
  href,
}: {
  result: Page<unknown>;
  /** What the list contains, such as "deliveries". */
  items: string;
  path: string;
  entries: SearchEntry[];
  href: PagingHref;
}) {
    const { content, page, size, totalElements, totalPages } = result;

    const start = page * size + 1;
    const end = page * size + content.length;
    const last = totalPages - 1;

    return (
        // Equal side columns keep the navigation centered.
        <div className="mt-4 grid items-center justify-items-center
                        gap-4 text-sm md:grid-cols-[1fr_auto_1fr]">

            <p className="text-muted md:justify-self-start">
                {start}–{end} of {totalElements} {items}
            </p>

            {/* gap-2 sets the space between the page boxes. */}
            <nav
                aria-label="Pagination"
                className="flex items-center gap-2"
            >
                <PageArrow
                    label="Previous page"
                    icon={ChevronLeft}
                    page={page - 1}
                    disabled={page === 0}
                    href={href}
                />

                <PageLink
                    page={0}
                    selected={page === 0}
                    href={href}
                />

                {totalPages > 2 && (
                    <PageInput
                        page={page}
                        totalPages={totalPages}
                        path={path}
                        entries={entries}
                    />
                )}

                {totalPages > 1 && (
                    <PageLink
                        page={last}
                        selected={page === last}
                        href={href}
                    />
                )}

                <PageArrow
                    label="Next page"
                    icon={ChevronRight}
                    page={page + 1}
                    disabled={page >= last}
                    href={href}
                />
            </nav>

            <nav
                aria-label="Page size"
                className="flex items-center gap-1
                           md:justify-self-end"
            >
                {PAGE_SIZES.map((option) => (
                    <Link
                        key={option}
                        href={href({ size: option })}
                        aria-label={`${option} per page`}
                        aria-current={
                            option === size ? "true" : undefined
                        }
                        className={option === size
                            ? SELECTED_STYLE
                            : LINK_STYLE}
                    >
                        {option}
                    </Link>
                ))}
            </nav>
        </div>
    );
}

function PageLink({
  page,
  selected,
  href,
}: {
  page: number;
  selected: boolean;
  href: PagingHref;
}) {
    return (
        <Link
            href={href({ page })}
            aria-label={`Page ${page + 1}`}
            aria-current={selected ? "page" : undefined}
            className={`${ITEM_STYLE} border text-primary
                        hover:bg-primary-container
                ${selected
                ? "border-primary bg-primary-container"
                : "border-border bg-primary-container/30"
            }`}
        >
            {page + 1}
        </Link>
    );
}

/**
 * The current page: type another number, then press Enter.
 * Empty on the first and last pages, which have their own link.
 */
function PageInput({
  page,
  totalPages,
  path,
  entries,
}: {
  page: number;
  totalPages: number;
  path: string;
  entries: SearchEntry[];
}) {
    const current = page > 0 && page < totalPages - 1;

    return (
        <Form action={path}>
            <SearchFields entries={entries} />

            <input
                type="number"
                name="page"
                defaultValue={current ? page + 1 : ""}
                placeholder="P"
                min={1}
                max={totalPages}
                required
                aria-label={`Page number, from 1 to ${totalPages}`}
                aria-current={current ? "page" : undefined}
                className="h-10 w-14 rounded-xl border border-primary
                           bg-primary-container text-center
                           font-medium text-primary
                           placeholder-shown:border-border
                           placeholder-shown:bg-surface
                           placeholder:text-muted
                           focus:placeholder:text-transparent
                           [appearance:textfield]
                           [&::-webkit-inner-spin-button]:appearance-none
                           [&::-webkit-outer-spin-button]:appearance-none"
            />
        </Form>
    );
}

function PageArrow({
  label,
  icon: Icon,
  page,
  disabled,
  href,
}: {
  label: string;
  icon: LucideIcon;
  page: number;
  disabled: boolean;
  href: PagingHref;
}) {
    const icon = (
        <Icon size={20} strokeWidth={2} aria-hidden="true" />
    );

    return disabled ? (
        <span
            role="link"
            aria-disabled="true"
            aria-label={label}
            className={`${ITEM_STYLE} cursor-not-allowed
                        text-muted opacity-40`}
        >
            {icon}
        </span>
    ) : (
        <Link
            href={href({ page })}
            aria-label={label}
            className={`${ITEM_STYLE} text-primary
                        hover:bg-primary-container`}
        >
            {icon}
        </Link>
    );
}

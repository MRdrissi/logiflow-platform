"use client";

import Form from "next/form";
import Link from "next/link";
import { useRef, useState, type FormEvent } from "react";

import { SlidersHorizontal, X } from "lucide-react";

import type {
    DeliveryStatus,
} from "@/lib/api/deliveries";

import {
    DeliverySearchFields,
} from "@/components/deliveries/delivery-search-fields";

import {
    deliveryStatusLabel,
} from "@/lib/deliveries/format";

import {
    clearFiltersHref,
    countAdvancedFilters,
    DELIVERIES_PAGE,
    SEARCHABLE_STATUSES,
    type DeliverySearch,
} from "@/lib/deliveries/search-params";

type Draft = Pick<
    DeliverySearch,
    "statuses" | "createdFrom" | "createdTo"
>;

const EMPTY_DRAFT: Draft = {
    statuses: [],
    createdFrom: "",
    createdTo: "",
};

export function AdvancedFilters({
  search,
}: {
  search: DeliverySearch;
}) {
    const dialog = useRef<HTMLDialogElement>(null);

    const [draft, setDraft] = useState<Draft>(EMPTY_DRAFT);

    const count = countAdvancedFilters(search);

    // YYYY-MM-DD values sort in chronological order.
    const reversed =
        draft.createdFrom !== "" &&
        draft.createdTo !== "" &&
        draft.createdFrom > draft.createdTo;

    function open() {
        // Start from the applied filters: a cancelled draft is forgotten.
        setDraft({
            statuses: search.statuses,
            createdFrom: search.createdFrom,
            createdTo: search.createdTo,
        });

        dialog.current?.showModal();
    }

    function close() {
        dialog.current?.close();
    }

    function toggle(status: DeliveryStatus, checked: boolean) {
        setDraft({
            ...draft,
            statuses: checked
                ? [...draft.statuses, status]
                : draft.statuses.filter(other => other !== status),
        });
    }

    function submit(event: FormEvent<HTMLFormElement>) {
        if (reversed) {
            event.preventDefault();
            return;
        }

        close();
    }

    return (
        <>
            <div className="group relative">
                <button
                    type="button"
                    onClick={open}
                    aria-haspopup="dialog"
                    className="primary-button min-w-64
                               group-hover:bg-primary-hover"
                >
                    <SlidersHorizontal
                        size={20}
                        strokeWidth={2}
                        aria-hidden="true"
                    />

                    Advanced filters
                </button>

                {count > 0 && <ClearFilters search={search} />}
            </div>

            <dialog
                ref={dialog}
                aria-labelledby="advanced-filters-title"
                className="m-auto w-[calc(100%-32px)] max-w-lg
                           rounded-xl border border-border
                           bg-surface p-6 text-foreground
                           backdrop:bg-foreground/50"
            >
                <Form action={DELIVERIES_PAGE} onSubmit={submit}>
                    <DeliverySearchFields
                        search={search}
                        except={[
                            "statuses",
                            "createdFrom",
                            "createdTo",
                        ]}
                    />

                    <div className="flex items-center justify-between">
                        <h2
                            id="advanced-filters-title"
                            className="section-title"
                        >
                            Advanced filters
                        </h2>

                        <button
                            type="button"
                            onClick={close}
                            className="flex size-10 items-center
                                       justify-center rounded-full
                                       text-muted hover:bg-background"
                        >
                            <X
                                size={24}
                                strokeWidth={2}
                                aria-hidden="true"
                            />

                            <span className="sr-only">Close</span>
                        </button>
                    </div>

                    <fieldset className="mt-6">
                        <legend className="text-sm font-medium">
                            Delivery status
                        </legend>

                        <div className="mt-3 flex flex-wrap gap-6">
                            {SEARCHABLE_STATUSES.map((status) => (
                                <label
                                    key={status}
                                    className="flex items-center
                                               gap-2 text-sm"
                                >
                                    <input
                                        type="checkbox"
                                        name="statuses"
                                        value={status}
                                        checked={draft.statuses
                                            .includes(status)}
                                        onChange={(event) => toggle(
                                            status,
                                            event.target.checked
                                        )}
                                        className="size-5
                                                   accent-primary"
                                    />

                                    {deliveryStatusLabel(status)}
                                </label>
                            ))}
                        </div>

                        <p className="mt-3 text-sm text-muted">
                            Leave blank to include all deliveries.
                        </p>
                    </fieldset>

                    <div className="mt-6 grid gap-4 sm:grid-cols-2">
                        <label className="text-sm font-medium">
                            Created from

                            <input
                                type="date"
                                name="createdFrom"
                                value={draft.createdFrom}
                                onChange={(event) => setDraft({
                                    ...draft,
                                    createdFrom: event.target.value,
                                })}
                                className="text-input mt-2 w-full"
                            />
                        </label>

                        <label className="text-sm font-medium">
                            Created to

                            <input
                                type="date"
                                name="createdTo"
                                value={draft.createdTo}
                                onChange={(event) => setDraft({
                                    ...draft,
                                    createdTo: event.target.value,
                                })}
                                aria-invalid={reversed}
                                aria-describedby={
                                    reversed
                                        ? "advanced-filters-error"
                                        : undefined
                                }
                                className="text-input mt-2 w-full"
                            />
                        </label>
                    </div>

                    {reversed && (
                        <p
                            id="advanced-filters-error"
                            role="alert"
                            className="mt-3 text-sm text-error"
                        >
                            The start date must not be after
                            the end date.
                        </p>
                    )}

                    <div className="mt-8 flex flex-wrap
                                    items-center gap-3">
                        <button
                            type="button"
                            onClick={() => setDraft(EMPTY_DRAFT)}
                            className="mr-auto text-sm font-semibold
                                       text-primary hover:underline"
                        >
                            Reset all
                        </button>

                        <button
                            type="button"
                            onClick={close}
                            className="outlined-button"
                        >
                            Cancel
                        </button>

                        <button
                            type="submit"
                            className="primary-button"
                        >
                            Apply filters
                        </button>
                    </div>
                </Form>
            </dialog>
        </>
    );
}

/**
 * Shows the number of filters. It becomes a cross on hover or keyboard
 * focus, and always on touch screens, which have no hover.
 */
function ClearFilters({ search }: { search: DeliverySearch }) {
    const count = countAdvancedFilters(search);

    return (
        <Link
            href={clearFiltersHref(search)}
            aria-label={`Clear filters (${count} applied)`}
            className="absolute -right-2 -top-2 grid size-6
                       place-items-center rounded-full
                       border border-primary bg-primary-container
                       text-xs font-semibold text-primary
                       transition duration-200 hover:brightness-90
                       *:col-start-1 *:row-start-1
                       *:transition *:duration-200
                       motion-reduce:transition-none
                       motion-reduce:*:transition-none
                       group-hover:scale-135
                       group-has-[:focus-visible]:scale-135
                       [@media(hover:none)]:scale-135"
        >
            <span
                className="group-hover:opacity-0
                           group-has-[:focus-visible]:opacity-0
                           [@media(hover:none)]:opacity-0"
            >
                {count}
            </span>

            <X
                size={14}
                strokeWidth={2.5}
                aria-hidden="true"
                className="-rotate-90 opacity-0
                           group-hover:rotate-0
                           group-hover:opacity-100
                           group-has-[:focus-visible]:rotate-0
                           group-has-[:focus-visible]:opacity-100
                           [@media(hover:none)]:rotate-0
                           [@media(hover:none)]:opacity-100"
            />
        </Link>
    );
}

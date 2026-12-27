"use client";

import Form from "next/form";
import Link from "next/link";
import { useRef, type FormEvent, type ReactNode } from "react";

import { SlidersHorizontal, X } from "lucide-react";

/** The window of the advanced filters. The caller holds their draft. */
export function FilterDialog({
  path,
  count,
  clearHref,
  invalid = false,
  onOpen,
  onReset,
  children,
}: {
  path: string;
  /** Number of applied filters. */
  count: number;
  clearHref: string;
  /** Prevents applying the draft. */
  invalid?: boolean;
  onOpen: () => void;
  onReset: () => void;
  children: ReactNode;
}) {
    const dialog = useRef<HTMLDialogElement>(null);

    function open() {
        onOpen();
        dialog.current?.showModal();
    }

    function close() {
        dialog.current?.close();
    }

    function submit(event: FormEvent<HTMLFormElement>) {
        if (invalid) {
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

                {count > 0 && (
                    <ClearFilters count={count} href={clearHref} />
                )}
            </div>

            <dialog
                ref={dialog}
                aria-labelledby="advanced-filters-title"
                className="m-auto w-[calc(100%-32px)] max-w-lg
                           rounded-xl border border-border
                           bg-surface p-6 text-foreground
                           backdrop:bg-foreground/50"
            >
                <Form action={path} onSubmit={submit}>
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

                    {children}

                    <div className="mt-8 flex flex-wrap
                                    items-center gap-3">
                        <button
                            type="button"
                            onClick={onReset}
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
function ClearFilters({
  count,
  href,
}: {
  count: number;
  href: string;
}) {
    return (
        <Link
            href={href}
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

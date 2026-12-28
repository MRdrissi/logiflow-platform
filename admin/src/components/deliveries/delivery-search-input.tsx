"use client";

import { useRouter } from "next/navigation";
import { useEffect, useRef } from "react";

import {
    deliverySearchHref,
    type DeliverySearch,
} from "@/lib/deliveries/search-params";

/** Wait for a short pause instead of sending a request per letter. */
const TYPING_PAUSE_MS = 300;

export function DeliverySearchInput({
  search,
}: {
  search: DeliverySearch;
}) {
    const router = useRouter();

    const input = useRef<HTMLInputElement>(null);
    const latest = useRef(search);
    const timer = useRef<number | undefined>(undefined);

    useEffect(() => {
        latest.current = search;

        // Follow the URL, but never replace a text being typed.
        if (
            input.current &&
            input.current !== document.activeElement
        ) {
            input.current.value = search.search;
        }
    }, [search]);

    useEffect(() => () => window.clearTimeout(timer.current), []);

    function apply(text: string) {
        if (text !== latest.current.search) {
            // Replace: typing must not fill the browser history.
            router.replace(
                deliverySearchHref(latest.current, { search: text }),
                { scroll: false }
            );
        }
    }

    return (
        <input
            ref={input}
            type="search"
            defaultValue={search.search}
            onChange={(event) => {
                const text = event.target.value.trim();

                window.clearTimeout(timer.current);
                timer.current = window.setTimeout(
                    () => apply(text),
                    TYPING_PAUSE_MS
                );
            }}
            maxLength={400}
            autoComplete="off"
            aria-label="Search by reference or address"
            placeholder="Search by reference or address"
            className="text-input min-w-64 flex-1"
        />
    );
}

"use client";

import { useRouter } from "next/navigation";
import { useEffect, useRef } from "react";

import {
    listHref,
    type SearchEntry,
} from "@/lib/search/list-url";

/** Wait for a short pause instead of sending a request per letter. */
const TYPING_PAUSE_MS = 300;

/** Searches while typing. The other criteria stay in the URL. */
export function SearchInput({
  path,
  entries,
  text,
  label,
  maxLength,
}: {
  path: string;
  entries: SearchEntry[];
  text: string;
  label: string;
  maxLength: number;
}) {
    const router = useRouter();

    const input = useRef<HTMLInputElement>(null);
    const latest = useRef({ entries, text });
    const timer = useRef<number | undefined>(undefined);

    useEffect(() => {
        latest.current = { entries, text };

        // Follow the URL, but never replace a text being typed.
        if (
            input.current &&
            input.current !== document.activeElement
        ) {
            input.current.value = text;
        }
    }, [entries, text]);

    useEffect(() => () => window.clearTimeout(timer.current), []);

    function apply(newText: string) {
        if (newText !== latest.current.text) {
            const others = latest.current.entries.filter(
                ([name]) => name !== "search" && name !== "page"
            );

            // Replace: typing must not fill the browser history.
            router.replace(
                listHref(path, [["search", newText], ...others]),
                { scroll: false }
            );
        }
    }

    return (
        <input
            ref={input}
            type="search"
            defaultValue={text}
            onChange={(event) => {
                const newText = event.target.value.trim();

                window.clearTimeout(timer.current);
                timer.current = window.setTimeout(
                    () => apply(newText),
                    TYPING_PAUSE_MS
                );
            }}
            maxLength={maxLength}
            autoComplete="off"
            aria-label={label}
            placeholder={label}
            className="text-input min-w-64 flex-1"
        />
    );
}

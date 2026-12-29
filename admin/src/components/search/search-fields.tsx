import type {
    SearchEntry,
} from "@/lib/search/list-url";

/**
 * Keeps the other criteria when a form is submitted. The page is left out:
 * new criteria start from the first page.
 */
export function SearchFields({
  entries,
  except = [],
}: {
  entries: SearchEntry[];
  except?: readonly string[];
}) {
    return entries
        .filter(([name]) => name !== "page" && !except.includes(name))
        .map(([name, value]) => (
            <input
                key={`${name}-${value}`}
                type="hidden"
                name={name}
                value={value}
            />
        ));
}

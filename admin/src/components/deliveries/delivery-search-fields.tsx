import {
    deliverySearchEntries,
    type DeliverySearch,
} from "@/lib/deliveries/search-params";

/**
 * Keeps the other criteria when a form is submitted. The page is left out:
 * new criteria start from the first page.
 */
export function DeliverySearchFields({
  search,
  except,
}: {
  search: DeliverySearch;
  except: readonly (keyof DeliverySearch)[];
}) {
    const excluded: readonly string[] = [...except, "page"];

    return deliverySearchEntries(search)
        .filter(([name]) => !excluded.includes(name))
        .map(([name, value]) => (
            <input
                key={`${name}-${value}`}
                type="hidden"
                name={name}
                value={value}
            />
        ));
}

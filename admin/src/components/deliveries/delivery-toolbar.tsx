import {
    AdvancedFilters,
} from "@/components/deliveries/advanced-filters";

import {
    DeliverySearchInput,
} from "@/components/deliveries/delivery-search-input";

import {
    shortClientId,
} from "@/lib/deliveries/format";

import {
    deliverySearchHref,
    type DeliverySearch,
} from "@/lib/deliveries/search-params";

export function DeliveryToolbar({
  search,
}: {
  search: DeliverySearch;
}) {
    return (
        <div className="mt-6">
            <div role="search" className="flex flex-wrap gap-3">
                <DeliverySearchInput search={search} />

                {/* The key resets the window when the URL changes. */}
                <AdvancedFilters
                    key={deliverySearchHref(search)}
                    search={search}
                />
            </div>

            {search.clientId && (
                <p className="mt-4 text-sm text-muted">
                    Client {shortClientId(search.clientId)}
                </p>
            )}
        </div>
    );
}

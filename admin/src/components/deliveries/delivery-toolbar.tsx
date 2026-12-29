import {
    AdvancedFilters,
    type DriverOption,
} from "@/components/deliveries/advanced-filters";

import {
    SearchInput,
} from "@/components/search/search-input";

import {
    shortClientId,
} from "@/lib/deliveries/format";

import {
    DELIVERIES_PAGE,
    deliverySearchEntries,
    deliverySearchHref,
    type DeliverySearch,
} from "@/lib/deliveries/search-params";

export function DeliveryToolbar({
  search,
  drivers,
}: {
  search: DeliverySearch;
  drivers: DriverOption[] | undefined;
}) {
    return (
        <div className="mt-6">
            <div role="search" className="flex flex-wrap gap-3">
                <SearchInput
                    path={DELIVERIES_PAGE}
                    entries={deliverySearchEntries(search)}
                    text={search.search}
                    label="Search by reference or address"
                    maxLength={400}
                />

                {/* The key resets the window when the URL changes. */}
                <AdvancedFilters
                    key={deliverySearchHref(search)}
                    search={search}
                    drivers={drivers}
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

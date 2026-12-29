import {
    DriverFilters,
} from "@/components/drivers/driver-filters";

import {
    SearchInput,
} from "@/components/search/search-input";

import {
    DRIVERS_PAGE,
    driverSearchEntries,
    driverSearchHref,
    type DriverSearch,
} from "@/lib/drivers/search-params";

export function DriverToolbar({
  search,
}: {
  search: DriverSearch;
}) {
    return (
        <div role="search" className="mt-6 flex flex-wrap gap-3">
            <SearchInput
                path={DRIVERS_PAGE}
                entries={driverSearchEntries(search)}
                text={search.search}
                label="Search by name, email, phone or license plate"
                maxLength={254}
            />

            {/* The key resets the window when the URL changes. */}
            <DriverFilters
                key={driverSearchHref(search)}
                search={search}
            />
        </div>
    );
}

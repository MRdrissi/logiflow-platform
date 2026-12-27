"use client";

import { useState } from "react";

import {
    FilterDialog,
} from "@/components/search/filter-dialog";

import {
    SearchFields,
} from "@/components/search/search-fields";

import {
    accountStatusLabel,
    availabilityLabel,
} from "@/lib/drivers/format";

import {
    clearFiltersHref,
    countAdvancedFilters,
    DRIVERS_PAGE,
    driverSearchEntries,
    SEARCHABLE_ACCOUNT_STATUSES,
    SEARCHABLE_AVAILABILITIES,
    type DriverSearch,
} from "@/lib/drivers/search-params";

type Draft = Pick<DriverSearch, "accountStatus" | "availability">;

const EMPTY_DRAFT: Draft = { accountStatus: "", availability: "" };

export function DriverFilters({
  search,
}: {
  search: DriverSearch;
}) {
    const [draft, setDraft] = useState<Draft>(EMPTY_DRAFT);

    return (
        <FilterDialog
            path={DRIVERS_PAGE}
            count={countAdvancedFilters(search)}
            clearHref={clearFiltersHref(search)}
            // Start from the applied filters: a cancelled draft is forgotten.
            onOpen={() => setDraft({
                accountStatus: search.accountStatus,
                availability: search.availability,
            })}
            onReset={() => setDraft(EMPTY_DRAFT)}
        >
            <SearchFields
                entries={driverSearchEntries(search)}
                except={["accountStatus", "availability"]}
            />

            <Choice
                legend="Account status"
                name="accountStatus"
                values={SEARCHABLE_ACCOUNT_STATUSES}
                label={accountStatusLabel}
                selected={draft.accountStatus}
                onSelect={accountStatus =>
                    setDraft({ ...draft, accountStatus })}
            />

            <Choice
                legend="Availability"
                name="availability"
                values={SEARCHABLE_AVAILABILITIES}
                label={availabilityLabel}
                selected={draft.availability}
                onSelect={availability =>
                    setDraft({ ...draft, availability })}
            />
        </FilterDialog>
    );
}

/** One value at most: the API accepts a single value for each filter. */
function Choice<T extends string>({
  legend,
  name,
  values,
  label,
  selected,
  onSelect,
}: {
  legend: string;
  name: string;
  values: readonly T[];
  label: (value: T) => string;
  selected: T | "";
  onSelect: (value: T | "") => void;
}) {
    const options: (T | "")[] = ["", ...values];

    return (
        <fieldset className="mt-6">
            <legend className="text-sm font-medium">
                {legend}
            </legend>

            <div className="mt-3 flex flex-wrap gap-x-6 gap-y-3">
                {options.map((option) => (
                    <label
                        key={option}
                        className="flex items-center gap-2 text-sm"
                    >
                        <input
                            type="radio"
                            name={name}
                            value={option}
                            checked={selected === option}
                            onChange={() => onSelect(option)}
                            className="size-5 accent-primary"
                        />

                        {option === "" ? "All" : label(option)}
                    </label>
                ))}
            </div>
        </fieldset>
    );
}

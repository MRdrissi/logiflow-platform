"use client";

import { useState } from "react";

import type {
    DeliveryStatus,
} from "@/lib/api/deliveries";

import {
    FilterDialog,
} from "@/components/search/filter-dialog";

import {
    SearchFields,
} from "@/components/search/search-fields";

import {
    deliveryAlertLabel,
    deliveryStatusLabel,
} from "@/lib/deliveries/format";

import {
    ALERT_FILTERS,
    clearFiltersHref,
    countAdvancedFilters,
    DELIVERIES_PAGE,
    deliverySearchEntries,
    SEARCHABLE_STATUSES,
    type DeliverySearch,
} from "@/lib/deliveries/search-params";

/** A driver that the filter offers. */
export type DriverOption = { id: string; name: string };

type Draft = Pick<
    DeliverySearch,
    "statuses" | "createdFrom" | "createdTo" | "driverId" | "alert"
>;

const EMPTY_DRAFT: Draft = {
    statuses: [],
    createdFrom: "",
    createdTo: "",
    driverId: "",
    alert: "",
};

export function AdvancedFilters({
  search,
  drivers,
}: {
  search: DeliverySearch;
  /** Undefined when the drivers could not be loaded. */
  drivers: DriverOption[] | undefined;
}) {
    const [draft, setDraft] = useState<Draft>(EMPTY_DRAFT);

    // YYYY-MM-DD values sort in chronological order.
    const reversed =
        draft.createdFrom !== "" &&
        draft.createdTo !== "" &&
        draft.createdFrom > draft.createdTo;

    function toggle(status: DeliveryStatus, checked: boolean) {
        setDraft({
            ...draft,
            statuses: checked
                ? [...draft.statuses, status]
                : draft.statuses.filter(other => other !== status),
        });
    }

    return (
        <FilterDialog
            path={DELIVERIES_PAGE}
            count={countAdvancedFilters(search)}
            clearHref={clearFiltersHref(search)}
            invalid={reversed}
            // Start from the applied filters: a cancelled draft is forgotten.
            onOpen={() => setDraft({
                statuses: search.statuses,
                createdFrom: search.createdFrom,
                createdTo: search.createdTo,
                driverId: search.driverId,
                alert: search.alert,
            })}
            onReset={() => setDraft(EMPTY_DRAFT)}
        >
            <SearchFields
                entries={deliverySearchEntries(search)}
                except={[
                    "statuses", "createdFrom", "createdTo", "driverId",
                    "alerts",
                ]}
            />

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

            <div className="mt-6 grid gap-4 sm:grid-cols-2">
                <label className="text-sm font-medium">
                    Driver

                    <select
                        name="driverId"
                        value={draft.driverId}
                        onChange={(event) => setDraft({
                            ...draft,
                            driverId: event.target.value,
                        })}
                        className="text-input mt-2 w-full"
                    >
                        <option value="">Any driver</option>

                        {/* Keep an applied driver that the list lacks. */}
                        {draft.driverId !== "" &&
                            !drivers?.some(d => d.id === draft.driverId) && (
                            <option value={draft.driverId}>
                                Driver {draft.driverId.slice(0, 8)}
                            </option>
                        )}

                        {drivers?.map((driver) => (
                            <option key={driver.id} value={driver.id}>
                                {driver.name}
                            </option>
                        ))}
                    </select>
                </label>

                <label className="text-sm font-medium">
                    Operational alerts

                    <select
                        name="alerts"
                        value={draft.alert}
                        onChange={(event) => setDraft({
                            ...draft,
                            alert: ALERT_FILTERS.find(
                                alert => alert === event.target.value
                            ) ?? "",
                        })}
                        className="text-input mt-2 w-full"
                    >
                        <option value="">All deliveries</option>

                        {ALERT_FILTERS.map((alert) => (
                            <option key={alert} value={alert}>
                                {alert === "ALL"
                                    ? "All alerts"
                                    : deliveryAlertLabel(alert)}
                            </option>
                        ))}
                    </select>
                </label>
            </div>

            {!drivers && (
                <p className="mt-3 text-sm text-muted">
                    The list of drivers is unavailable.
                </p>
            )}
        </FilterDialog>
    );
}

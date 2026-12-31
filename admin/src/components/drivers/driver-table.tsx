import Link from "next/link";

import { Eye, Pencil } from "lucide-react";

import {
    AccountStatusBadge,
    AvailabilityBadge,
} from "@/components/drivers/driver-badges";

import {
    TableCell,
} from "@/components/ui/table-cell";

import type { Driver } from "@/lib/api/drivers";

import {
    activityLabel,
    driverName,
    vehicleName,
} from "@/lib/drivers/format";

import {
    editDriverHref,
    openDriverHref,
    type DriverSearch,
} from "@/lib/drivers/search-params";

/*
 * Below the lg breakpoint, the columns no longer fit: each row becomes
 * a block of labelled values instead of scrolling horizontally.
 *
 * One line per driver: the email and the registration number are left out,
 * but the search still finds them.
 */
export function DriverTable({
  drivers,
  search,
}: {
  drivers: Driver[];
  search: DriverSearch;
}) {
    return (
        <div className="relative mt-6 overflow-hidden rounded-xl
                        border border-border bg-surface">

            {/* Fixed columns: they stay in place on every page. */}
            <table className="w-full text-left text-sm
                              max-lg:block lg:table-fixed">
                <caption className="sr-only">
                    Drivers, by last name
                </caption>

                <thead className="bg-primary-container text-primary
                                  max-lg:hidden">
                    <tr className="*:px-3 *:py-3 *:font-semibold
                                   xl:*:px-4">
                        <th scope="col" className="w-[17%]">
                            Driver
                        </th>
                        <th scope="col" className="w-[13%]">
                            Phone
                        </th>
                        <th scope="col">Vehicle</th>
                        <th scope="col" className="w-[11%]">
                            Activity
                        </th>
                        <th scope="col" className="w-[12%]">
                            Availability
                        </th>
                        <th scope="col" className="w-[7%]">
                            Load
                        </th>
                        <th scope="col" className="w-[12%]">
                            Account
                        </th>
                        <th scope="col" className="w-[10%]">
                            <span className="sr-only">Actions</span>
                        </th>
                    </tr>
                </thead>

                <tbody className="max-lg:block">
                    {drivers.map((driver) => (
                        <DriverRow
                            key={driver.id}
                            driver={driver}
                            search={search}
                        />
                    ))}
                </tbody>
            </table>
        </div>
    );
}

function DriverRow({
  driver,
  search,
}: {
  driver: Driver;
  search: DriverSearch;
}) {
    return (
        <tr className="border-t border-border
                       max-lg:grid max-lg:grid-cols-2
                       max-lg:gap-4 max-lg:p-4
                       max-lg:first:border-t-0">
            <th
                scope="row"
                className="wrap-anywhere font-semibold text-primary
                           max-lg:col-span-2 lg:px-3 lg:py-4
                           xl:px-4"
            >
                {driverName(driver)}
            </th>

            <TableCell label="Phone">
                {driver.phoneNumber}
            </TableCell>

            <TableCell label="Vehicle">
                {vehicleName(driver.vehicle)}
            </TableCell>

            <TableCell label="Activity">
                {activityLabel(driver.activity)}
            </TableCell>

            <TableCell label="Availability">
                <AvailabilityBadge availability={driver.availability} />
            </TableCell>

            <TableCell label="Load">
                {driver.load.parcelCount}
            </TableCell>

            <TableCell label="Account">
                <AccountStatusBadge status={driver.accountStatus} />
            </TableCell>

            <td className="max-lg:col-span-2 lg:px-3 lg:py-4
                           xl:px-4">
                <div className="flex gap-5">
                    <Link
                        href={openDriverHref(search, driver.id)}
                        scroll={false}
                        aria-label={`View ${driverName(driver)}`}
                        className={`${ACTION_STYLE} text-primary
                                    hover:bg-primary-container`}
                    >
                        <Eye
                            size={20}
                            strokeWidth={2}
                            aria-hidden="true"
                        />
                    </Link>

                    <EditLink driver={driver} search={search} />
                </div>
            </td>
        </tr>
    );
}

const ACTION_STYLE =
    "-m-2.5 inline-flex size-10 items-center justify-center " +
    "rounded-full";

/** Nothing can be edited while the driver is on a route. */
function EditLink({
  driver,
  search,
}: {
  driver: Driver;
  search: DriverSearch;
}) {
    const label = `Edit ${driverName(driver)}`;
    const icon = <Pencil size={20} strokeWidth={2} aria-hidden="true" />;

    return driver.availability === "BUSY" ? (
        <span
            role="link"
            aria-disabled="true"
            aria-label={label}
            className={`${ACTION_STYLE} cursor-not-allowed
                        text-muted opacity-40`}
        >
            {icon}
        </span>
    ) : (
        <Link
            href={editDriverHref(search, driver.id)}
            scroll={false}
            aria-label={label}
            className={`${ACTION_STYLE} text-primary
                        hover:bg-primary-container`}
        >
            {icon}
        </Link>
    );
}

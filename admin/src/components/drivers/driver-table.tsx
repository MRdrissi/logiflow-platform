import {
    AccountStatusBadge,
    AvailabilityBadge,
} from "@/components/drivers/driver-badges";

import {
    TableCell,
} from "@/components/ui/table-cell";

import type { Driver } from "@/lib/api/drivers";

import {
    driverName,
    vehicleName,
} from "@/lib/drivers/format";

/*
 * Below the lg breakpoint, the columns no longer fit: each row becomes
 * a block of labelled values instead of scrolling horizontally.
 *
 * One line per driver: the email and the registration number are left out,
 * but the search still finds them.
 */
export function DriverTable({ drivers }: { drivers: Driver[] }) {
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
                        <th scope="col" className="w-[22%]">
                            Driver
                        </th>
                        <th scope="col" className="w-[17%]">
                            Phone
                        </th>
                        <th scope="col">Vehicle</th>
                        <th scope="col" className="w-[15%]">
                            Availability
                        </th>
                        <th scope="col" className="w-[10%]">
                            Load
                        </th>
                        <th scope="col" className="w-[15%]">
                            Account
                        </th>
                    </tr>
                </thead>

                <tbody className="max-lg:block">
                    {drivers.map((driver) => (
                        <DriverRow key={driver.id} driver={driver} />
                    ))}
                </tbody>
            </table>
        </div>
    );
}

function DriverRow({ driver }: { driver: Driver }) {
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

            <TableCell label="Availability">
                <AvailabilityBadge availability={driver.availability} />
            </TableCell>

            <TableCell label="Load">
                {driver.load.parcelCount}
            </TableCell>

            <TableCell label="Account">
                <AccountStatusBadge status={driver.accountStatus} />
            </TableCell>
        </tr>
    );
}

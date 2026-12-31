import Link from "next/link";

import {
    Car,
    Clock,
    Package,
    Route,
    UserRound,
} from "lucide-react";

import {
    DriverStatusBadge,
} from "@/components/drivers/driver-badges";

import {
    InvitationButton,
} from "@/components/drivers/invitation-button";

import {
    CollapsibleSection,
} from "@/components/ui/collapsible-section";

import { Item, ItemList } from "@/components/ui/item-list";

import type { Driver, DriverActivity } from "@/lib/api/drivers";

import {
    activityLabel,
    awaitsFirstAccess,
    driverName,
    parcelCountLabel,
    progressLabel,
    shiftLabel,
    vehicleName,
    vehicleTypeLabel,
} from "@/lib/drivers/format";

import { formatInstant } from "@/lib/format-instant";

export function DriverDetails({
  driver,
  editHref,
}: {
  driver: Driver;
  editHref: string;
}) {
    const { vehicle, load } = driver;

    const parcels = parcelCountLabel(load.parcelCount);
    const shift = shiftLabel(driver.shiftStartedAt);

    return (
        <>
            {/* The right padding leaves room for the close button. */}
            <header
                className="sticky top-0 border-b border-border
                           bg-surface py-4 pl-6 pr-16"
            >
                <div className="flex flex-wrap items-center gap-4">
                    <h2 className="section-title text-primary
                                   wrap-anywhere">
                        {driverName(driver)}
                    </h2>

                    <DriverStatusBadge
                        accountStatus={driver.accountStatus}
                        availability={driver.availability}
                    />
                </div>

                <p className="mt-3 text-xs text-muted">
                    {driver.depot.name}
                </p>

                <p className="mt-1 text-xs text-muted">
                    Created{" "}
                    <time dateTime={driver.createdAt}>
                        {formatInstant(driver.createdAt)}
                    </time>
                </p>
            </header>

            <div className="grid gap-3 p-6">
                <CollapsibleSection
                    title="Contact"
                    icon={UserRound}
                    summary={driver.phoneNumber}
                >
                    <ItemList>
                        <Item label="Email" wide>{driver.email}</Item>
                        <Item label="Phone">{driver.phoneNumber}</Item>
                    </ItemList>
                </CollapsibleSection>

                <CollapsibleSection
                    title="Vehicle"
                    icon={Car}
                    summary={`${vehicleName(vehicle)}, ` +
                        vehicle.registrationNumber}
                >
                    <ItemList>
                        <Item label="Brand and model">
                            {vehicleName(vehicle)}
                        </Item>

                        <Item label="License plate">
                            {vehicle.registrationNumber}
                        </Item>

                        <Item label="Type" wide>
                            {vehicleTypeLabel(vehicle.type)}
                        </Item>

                        <Item label="Maximum weight">
                            {vehicle.maxWeightKg} kg
                        </Item>

                        <Item label="Maximum volume">
                            {vehicle.maxVolumeM3} m³
                        </Item>
                    </ItemList>
                </CollapsibleSection>

                <RouteSection activity={driver.activity} />

                <CollapsibleSection
                    title="Current load"
                    icon={Package}
                    summary={`${parcels}, ${load.weightKg} kg`}
                >
                    <ItemList>
                        <Item label="On board" wide>{parcels}</Item>

                        <Item label="Weight">
                            {load.weightKg} of {vehicle.maxWeightKg} kg
                        </Item>

                        <Item label="Volume">
                            {load.volumeM3} of {vehicle.maxVolumeM3} m³
                        </Item>
                    </ItemList>
                </CollapsibleSection>

                <CollapsibleSection
                    title="Shift"
                    icon={Clock}
                    summary={shift}
                >
                    <p className="text-sm">{shift}</p>
                </CollapsibleSection>

                <div className="mt-3 flex flex-wrap justify-end gap-3">
                    {awaitsFirstAccess(driver.accountStatus) && (
                        <InvitationButton driverId={driver.id} />
                    )}

                    {/* Nothing can be edited during a route. */}
                    {driver.availability === "BUSY" ? (
                        <span
                            role="link"
                            aria-disabled="true"
                            className="primary-button cursor-not-allowed
                                       bg-border text-muted"
                        >
                            Edit driver
                        </span>
                    ) : (
                        <Link
                            href={editHref}
                            // Going back must not open the panel again.
                            replace
                            scroll={false}
                            className="primary-button"
                        >
                            Edit driver
                        </Link>
                    )}
                </div>
            </div>
        </>
    );
}

function RouteSection({
  activity,
}: {
  activity: DriverActivity | null;
}) {
    const label = activityLabel(activity);

    return (
        <CollapsibleSection
            title="Current route"
            icon={Route}
            summary={activity
                ? `${label}, ${progressLabel(activity)}`
                : label}
        >
            {activity ? (
                <ItemList>
                    <Item label="Route">{activity.routeReference}</Item>

                    <Item label="Progress">
                        {progressLabel(activity)}
                    </Item>

                    <Item label="Next arrival" wide>
                        {activity.nextArrivalAt
                            ? formatInstant(activity.nextArrivalAt)
                            : "Not planned"}
                    </Item>
                </ItemList>
            ) : (
                <p className="text-sm">{label}</p>
            )}
        </CollapsibleSection>
    );
}

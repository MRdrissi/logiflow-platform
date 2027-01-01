import {
    Flag,
    MapPin,
    Package,
    Truck,
    type LucideIcon,
} from "lucide-react";

import {
    DeliveryHistorySection,
} from "@/components/deliveries/delivery-history";

import {
    DeliveryIncidents,
} from "@/components/deliveries/delivery-incidents";

import {
    DeliveryStatusBadge,
} from "@/components/deliveries/delivery-status-badge";

import {
    CollapsibleSection,
} from "@/components/ui/collapsible-section";

import { Item, ItemList } from "@/components/ui/item-list";

import type {
    Delivery,
    DeliveryHistory,
    DeliveryPoint,
} from "@/lib/api/deliveries";

import type { DriverRoute } from "@/lib/api/drivers";

import type {
    GatewayFailure,
} from "@/lib/api/gateway-client";

import type { Incident } from "@/lib/api/incidents";

import {
    cancellationReasonLabel,
    formatAddress,
    formatAmount,
    formatDay,
    formatParcelSize,
    formatTimeWindow,
    parcelCategoryLabel,
} from "@/lib/deliveries/format";

import {
    expectedArrival,
    timeOf,
} from "@/lib/deliveries/progress";

import { formatInstant } from "@/lib/format-instant";

export function DeliveryDetails({
  delivery,
  route,
  history,
  incidents,
}: {
  delivery: Delivery;
  /** Undefined without an assigned driver. */
  route: DriverRoute | GatewayFailure | undefined;
  history: DeliveryHistory | GatewayFailure;
  incidents: Incident[] | GatewayFailure;
}) {
    const { parcel, cancellation } = delivery;

    const category = parcelCategoryLabel(parcel.category);
    const weight = `${parcel.weightKg} kg`;
    const price = `${formatAmount(delivery.price)} MAD`;

    const events = typeof history === "string" ? [] : history.events;
    const arrival = expectedArrival(delivery.status, events);

    return (
        <>
            {/* The right padding leaves room for the close button. */}
            <header
                className="sticky top-0 border-b border-border
                           bg-surface py-4 pl-6 pr-16"
            >
                <div className="flex flex-wrap items-center gap-4">
                    <h2 className="section-title text-primary">
                        {delivery.reference}
                    </h2>

                    <DeliveryStatusBadge delivery={delivery} />
                </div>

                {/* The API gives no name for the client account. */}
                <p className="mt-3 text-xs text-muted wrap-anywhere">
                    Client {delivery.clientId}
                </p>

                <p className="mt-1 text-xs text-muted">
                    Created{" "}
                    <time dateTime={delivery.createdAt}>
                        {formatInstant(delivery.createdAt)}
                    </time>
                </p>
            </header>

            <div className="grid gap-3 p-6">
                {cancellation && (
                    <section
                        className="rounded-xl border border-error/30
                                   bg-error/5 p-4 text-sm"
                    >
                        <h3 className="text-base font-semibold text-error">
                            Cancellation
                        </h3>

                        <p className="mt-1">
                            {cancellationReasonLabel(
                                cancellation.reason
                            )}
                        </p>

                        {cancellation.comment && (
                            <p className="mt-1 text-muted wrap-anywhere">
                                {cancellation.comment}
                            </p>
                        )}
                    </section>
                )}

                <Stop
                    title="Pickup"
                    icon={MapPin}
                    contactLabel="Sender"
                    point={delivery.pickup}
                    doneLabel="Collected"
                    doneAt={timeOf(events, "DeliveryCollected")}
                />

                <Stop
                    title="Drop-off"
                    icon={Flag}
                    contactLabel="Recipient"
                    point={delivery.destination}
                    doneLabel="Delivered"
                    doneAt={timeOf(events, "DeliveryCompleted")}
                    arrival={arrival}
                />

                <CollapsibleSection
                    title="Package"
                    icon={Package}
                    summary={[category, weight, price].join(", ")}
                >
                    <ItemList>
                        <Item label="Category">
                            {category}
                            {parcel.fragile && " (fragile)"}
                        </Item>

                        <Item label="Price">{price}</Item>

                        <Item label="Weight">{weight}</Item>

                        <Item label="Dimensions">
                            {formatParcelSize(parcel)}
                        </Item>

                        <Item label="Description" wide>
                            {parcel.description}
                        </Item>
                    </ItemList>
                </CollapsibleSection>

                {route && (
                    <DriverSection
                        driver={delivery.driver}
                        route={route}
                    />
                )}

                <DeliveryIncidents
                    deliveryId={delivery.id}
                    incidents={incidents}
                />

                <DeliveryHistorySection
                    history={history}
                    incidents={incidents}
                />
            </div>
        </>
    );
}

/** Read only: the system alone assigns a driver. */
function DriverSection({
  driver,
  route,
}: {
  driver: Delivery["driver"];
  route: DriverRoute | GatewayFailure;
}) {
    const reference = typeof route === "string"
        ? "Route unavailable"
        : route.reference;

    return (
        <CollapsibleSection
            title="Assigned driver"
            icon={Truck}
            summary={[driver?.name, reference].filter(Boolean).join(", ")}
        >
            <ItemList>
                {driver ? (
                    <>
                        <Item label="Name">{driver.name}</Item>
                        <Item label="Phone">{driver.phoneNumber}</Item>
                        <Item label="Vehicle">{driver.vehicle}</Item>
                    </>
                ) : (
                    <Item label="Driver" wide>
                        Contact details not received yet
                    </Item>
                )}

                <Item label="Route">
                    {reference}
                    {typeof route !== "string" &&
                        `, ${formatDay(route.date)}`}
                </Item>
            </ItemList>
        </CollapsibleSection>
    );
}

function Stop({
  title,
  icon,
  contactLabel,
  point,
  doneLabel,
  doneAt,
  arrival,
}: {
  title: string;
  icon: LucideIcon;
  contactLabel: string;
  point: DeliveryPoint;
  doneLabel: string;
  /** Missing until the parcel has changed hands. */
  doneAt?: string;
  arrival?: ReturnType<typeof expectedArrival>;
}) {
    const timeWindow = formatTimeWindow(point.timeWindow);

    const progress = doneAt
        ? `${doneLabel} ${formatInstant(doneAt)}`
        : arrival && `ETA ${formatInstant(arrival.at)}`;

    return (
        <CollapsibleSection
            title={title}
            icon={icon}
            summary={`${point.address.city}, ${progress ?? timeWindow}`}
        >
            <ItemList>
                <Item label={contactLabel}>
                    {point.contact.fullName}
                </Item>

                <Item label="Phone">
                    {point.contact.phoneNumber}
                </Item>

                <Item label="Address" wide>
                    {formatAddress(point.address)}
                </Item>

                <Item label="Time window" wide>
                    {timeWindow}
                </Item>

                {doneAt && (
                    <Item label={doneLabel} wide>
                        {formatInstant(doneAt)}
                    </Item>
                )}

                {arrival && (
                    <Item label="ETA" wide>
                        {formatInstant(arrival.at)}

                        {arrival.delayMinutes > 0 && (
                            <span className="text-warning">
                                , {arrival.delayMinutes} min late
                            </span>
                        )}
                    </Item>
                )}

                {point.instructions && (
                    <Item label="Instructions" wide>
                        {point.instructions}
                    </Item>
                )}
            </ItemList>
        </CollapsibleSection>
    );
}

import type { ReactNode } from "react";

import {
    Flag,
    MapPin,
    Package,
    type LucideIcon,
} from "lucide-react";

import {
    CollapsibleSection,
} from "@/components/deliveries/collapsible-section";

import {
    DeliveryHistorySection,
} from "@/components/deliveries/delivery-history";

import {
    DeliveryStatusBadge,
} from "@/components/deliveries/delivery-status-badge";

import type {
    Delivery,
    DeliveryHistory,
    DeliveryPoint,
} from "@/lib/api/deliveries";

import type {
    GatewayFailure,
} from "@/lib/api/gateway-client";

import {
    cancellationReasonLabel,
    formatAddress,
    formatAmount,
    formatInstant,
    formatParcelSize,
    formatTimeWindow,
    parcelCategoryLabel,
} from "@/lib/deliveries/format";

export function DeliveryDetails({
  delivery,
  history,
}: {
  delivery: Delivery;
  history: DeliveryHistory | GatewayFailure;
}) {
    const { parcel, cancellation } = delivery;

    const category = parcelCategoryLabel(parcel.category);
    const weight = `${parcel.weightKg} kg`;
    const price = `${formatAmount(delivery.price)} MAD`;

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

                    <DeliveryStatusBadge status={delivery.status} />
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
                />

                <Stop
                    title="Drop-off"
                    icon={Flag}
                    contactLabel="Recipient"
                    point={delivery.destination}
                />

                <CollapsibleSection
                    title="Package"
                    icon={Package}
                    summary={[category, weight, price].join(", ")}
                >
                    <Items>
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
                    </Items>
                </CollapsibleSection>

                <DeliveryHistorySection history={history} />
            </div>
        </>
    );
}

function Stop({
  title,
  icon,
  contactLabel,
  point,
}: {
  title: string;
  icon: LucideIcon;
  contactLabel: string;
  point: DeliveryPoint;
}) {
    const timeWindow = formatTimeWindow(point.timeWindow);

    return (
        <CollapsibleSection
            title={title}
            icon={icon}
            summary={`${point.address.city}, ${timeWindow}`}
        >
            <Items>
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

                {point.instructions && (
                    <Item label="Instructions" wide>
                        {point.instructions}
                    </Item>
                )}
            </Items>
        </CollapsibleSection>
    );
}

function Items({ children }: { children: ReactNode }) {
    return (
        <dl className="grid grid-cols-2 gap-4 text-sm">
            {children}
        </dl>
    );
}

function Item({
  label,
  wide = false,
  children,
}: {
  label: string;
  /** Uses the full width of the section. */
  wide?: boolean;
  children: ReactNode;
}) {
    return (
        <div className={wide ? "col-span-2" : undefined}>
            <dt className="text-xs text-muted">{label}</dt>
            <dd className="mt-1 wrap-anywhere">{children}</dd>
        </div>
    );
}

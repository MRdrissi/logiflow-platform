import { History } from "lucide-react";

import {
    CollapsibleSection,
} from "@/components/ui/collapsible-section";

import type {
    DeliveryHistory,
} from "@/lib/api/deliveries";

import {
    failureMessages,
} from "@/lib/api/failure-messages";

import type {
    GatewayFailure,
} from "@/lib/api/gateway-client";

import {
    deliveryEventLabel,
} from "@/lib/deliveries/format";

import { formatInstant } from "@/lib/format-instant";

/** Business events, newest first as returned by the API. */
export function DeliveryHistorySection({
  history,
}: {
  history: DeliveryHistory | GatewayFailure;
}) {
    return (
        <CollapsibleSection
            title="Event history"
            icon={History}
            defaultOpen
        >
            {typeof history === "string" ? (
                <p role="alert" className="text-sm text-error">
                    {failureMessages[history]}
                </p>
            ) : (
                <ol className="grid gap-4 text-sm">
                    {history.events.map((event) => (
                        <li
                            key={event.version}
                            className="flex items-center gap-3"
                        >
                            <span
                                aria-hidden="true"
                                className={`size-2.5 shrink-0
                                            rounded-full
                                    ${event.status === "CANCELLED"
                                    ? "bg-error"
                                    : "bg-primary"
                                }`}
                            />

                            <time
                                dateTime={event.occurredAt}
                                className="w-32 shrink-0 text-muted"
                            >
                                {formatInstant(event.occurredAt)}
                            </time>

                            {deliveryEventLabel(event.type)}
                        </li>
                    ))}
                </ol>
            )}
        </CollapsibleSection>
    );
}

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

import type { Incident } from "@/lib/api/incidents";

import { historyLines } from "@/lib/deliveries/progress";

import { formatInstant } from "@/lib/format-instant";

const toneStyles = {
    default: "bg-primary",
    warning: "bg-warning",
    error: "bg-error",
};

/** Business events and transfers of the parcel, newest first. */
export function DeliveryHistorySection({
  history,
  incidents,
}: {
  history: DeliveryHistory | GatewayFailure;
  incidents: Incident[] | GatewayFailure;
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
                    {historyLines(
                        history.events,
                        typeof incidents === "string" ? [] : incidents,
                        history.deliveryId
                    ).map((line) => (
                        <li
                            key={line.key}
                            className="flex items-center gap-3"
                        >
                            <span
                                aria-hidden="true"
                                className={`size-2.5 shrink-0
                                            rounded-full
                                            ${toneStyles[line.tone]}`}
                            />

                            <time
                                dateTime={line.occurredAt}
                                className="w-32 shrink-0 text-muted"
                            >
                                {formatInstant(line.occurredAt)}
                            </time>

                            <div>
                                {line.label}

                                {line.driver && (
                                    <p className="text-xs text-muted">
                                        {line.driver}
                                    </p>
                                )}
                            </div>
                        </li>
                    ))}
                </ol>
            )}
        </CollapsibleSection>
    );
}

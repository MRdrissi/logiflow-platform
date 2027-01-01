import { TriangleAlert } from "lucide-react";

import {
    CollapsibleSection,
} from "@/components/ui/collapsible-section";

import { Item, ItemList } from "@/components/ui/item-list";

import type {
    GatewayFailure,
} from "@/lib/api/gateway-client";

import type { Incident } from "@/lib/api/incidents";

import {
    incidentReasonLabel,
    incidentState,
} from "@/lib/deliveries/progress";

import { formatInstant } from "@/lib/format-instant";

/** Read only: the system alone handles an incident. */
export function DeliveryIncidents({
  deliveryId,
  incidents,
}: {
  deliveryId: string;
  incidents: Incident[] | GatewayFailure;
}) {
    if (typeof incidents === "string") {
        return (
            <p role="alert" className="text-sm text-error">
                The incidents are unavailable.
            </p>
        );
    }

    return incidents.map((incident) => {
        const reason = incidentReasonLabel(incident.reason);
        const state = incidentState(incident, deliveryId);

        return (
            <CollapsibleSection
                key={incident.id}
                title={`Incident ${incident.reference}`}
                icon={TriangleAlert}
                summary={`${reason}, ${state.toLowerCase()}`}
            >
                <ItemList>
                    <Item label="Reason">{reason}</Item>
                    <Item label="State">{state}</Item>

                    <Item label="Reported by">
                        {incident.reportedBy}
                    </Item>

                    <Item label="Reported">
                        {formatInstant(incident.reportedAt)}
                    </Item>

                    <Item label="Route">
                        {incident.routeReference}
                    </Item>

                    {incident.description && (
                        <Item label="Description" wide>
                            {incident.description}
                        </Item>
                    )}
                </ItemList>
            </CollapsibleSection>
        );
    });
}

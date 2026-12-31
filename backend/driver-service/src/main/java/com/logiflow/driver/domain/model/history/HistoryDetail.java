package com.logiflow.driver.domain.model.history;

import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.mission.Mission;
import com.logiflow.driver.domain.model.transfer.Transfer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// A delivery that has ended for the driver. The transfer is null when there was none.
public record HistoryDetail(
        UUID deliveryId,
        String reference,
        HistoryOutcome outcome,
        Instant endedAt,
        Mission.Route route,
        String pickupCity,
        String destinationCity,
        List<ReportedIncident> incidents,
        CompletedTransfer transfer
) {

    public record ReportedIncident(
            UUID incidentId, String reference, IncidentReason reason, Instant reportedAt
    ) {

        static ReportedIncident of(Incident incident) {
            return new ReportedIncident(incident.id(), incident.reference(),
                    incident.reason(), incident.reportedAt());
        }
    }

    public record CompletedTransfer(
            String incidentReference, Transfer.Role role, Transfer.Party from, Transfer.Party to,
            Instant receivedAt
    ) {

        static CompletedTransfer of(Transfer transfer) {
            return new CompletedTransfer(transfer.incidentReference(), transfer.role(),
                    transfer.from(), transfer.to(), transfer.receivedAt());
        }
    }

    public static HistoryDetail of(
            HistoryEntry delivery, List<Incident> incidents, Transfer transfer
    ) {
        return new HistoryDetail(delivery.deliveryId(), delivery.reference(), delivery.outcome(),
                delivery.endedAt(), delivery.route(), delivery.pickupCity(), delivery.destinationCity(),
                incidents.stream().map(ReportedIncident::of).toList(),
                transfer == null ? null : CompletedTransfer.of(transfer));
    }
}

package com.logiflow.driver.dto.incident;

import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;

import java.util.UUID;

public record IncidentRequest(
        IncidentScope scope,
        IncidentReason reason,
        String description,
        UUID deliveryId,
        Incident.Position position
) {

    public ReportIncident toCommand(UUID incidentId) {
        return new ReportIncident(
                incidentId, scope, reason, description, deliveryId, position);
    }
}

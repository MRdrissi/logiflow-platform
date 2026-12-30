package com.logiflow.driver.domain.command;

import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;

import java.util.Objects;
import java.util.UUID;

// The key sent by the application identifies the incident: a repeated report finds it.
// The route is not sent: the system knows the current one.
public record ReportIncident(
        UUID incidentId,
        IncidentScope scope,
        IncidentReason reason,
        String description,
        UUID deliveryId,
        Incident.Position position
) {

    public static final int MAX_DESCRIPTION = 1000;

    public ReportIncident {

        Objects.requireNonNull(incidentId, "incidentId");
        description = description == null || description.isBlank() ? null : description.strip();

        if (scope == null) {
            throw new IllegalArgumentException("The scope of the incident is required");
        }
        if (reason == null) {
            throw new IllegalArgumentException("The reason of the incident is required");
        }
        if (!reason.accepts(scope)) {
            throw new IllegalArgumentException("This reason does not match the scope");
        }
        if ((scope == IncidentScope.DELIVERY) != (deliveryId != null)) {
            throw new IllegalArgumentException(
                    "The delivery is required for the scope DELIVERY only");
        }
        if (reason == IncidentReason.OTHER && description == null) {
            throw new IllegalArgumentException("A description is required for this reason");
        }
        if (description != null && description.length() > MAX_DESCRIPTION) {
            throw new IllegalArgumentException("The description is too long");
        }
    }

    public boolean matches(Incident incident) {
        return scope == incident.scope()
                && reason == incident.reason()
                && Objects.equals(description, incident.description())
                && Objects.equals(position, incident.position())
                && (deliveryId == null
                        || incident.operations().get(0).deliveryId().equals(deliveryId));
    }
}

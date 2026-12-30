package com.logiflow.driver.domain.model.incident;

// OTHER needs a description and accepts both scopes.
public enum IncidentReason {

    // Immobilizes the vehicle, so it always concerns the whole route.
    VEHICLE_BREAKDOWN(IncidentScope.ROUTE),
    SENDER_UNAVAILABLE(IncidentScope.DELIVERY),
    PARCEL_NOT_COMPLIANT(IncidentScope.DELIVERY),
    RECIPIENT_UNAVAILABLE(IncidentScope.DELIVERY),
    PARCEL_REFUSED(IncidentScope.DELIVERY),
    // The parcel could not change hands, for example without a valid code.
    HANDOVER_FAILED(IncidentScope.DELIVERY),
    OTHER(null);

    private final IncidentScope scope;

    IncidentReason(IncidentScope scope) {
        this.scope = scope;
    }

    public boolean accepts(IncidentScope reported) {
        return scope == null || scope == reported;
    }
}

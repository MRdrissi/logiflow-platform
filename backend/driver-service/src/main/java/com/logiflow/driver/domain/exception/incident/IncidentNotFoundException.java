package com.logiflow.driver.domain.exception.incident;

// Same answer for an unknown incident and for the incident of another driver.
public class IncidentNotFoundException extends RuntimeException {

    public IncidentNotFoundException() {
        super("Incident not found.");
    }
}

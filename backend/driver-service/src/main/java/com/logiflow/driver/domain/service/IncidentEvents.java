package com.logiflow.driver.domain.service;

import com.logiflow.driver.domain.model.incident.Incident;

// Must be called in the transaction that saves the incident.
public interface IncidentEvents {

    void reported(Incident incident);
}

package com.logiflow.driver.domain.repository.incident;

import com.logiflow.driver.domain.command.ReportIncident;
import com.logiflow.driver.domain.model.incident.Incident;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface IncidentStore {

    Optional<Incident> find(UUID incidentId);

    // Newest first.
    List<Incident> search(IncidentFilter filter);

    long count(IncidentFilter filter);

    // Parcels on board of a vehicle that broke down.
    boolean holdsParcelsToTransfer(UUID driverId);

    // The caller holds the lock of the driver and has checked that the deliveries are
    // current missions of the route.
    Incident insert(ReportIncident command, UUID driverId, String routeReference,
                    Set<UUID> deliveries, Set<UUID> onBoard, Instant reportedAt);
}

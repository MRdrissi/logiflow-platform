package com.logiflow.driver.controller.incident;

import com.logiflow.driver.application.query.IncidentQueries;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.repository.incident.IncidentFilter;
import com.logiflow.driver.dto.incident.IncidentPage;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// SecurityConfig reserves this path for ADMIN.
@RestController
@RequestMapping("/api/drivers/incidents")
public class IncidentSupervisionController {

    private final IncidentQueries incidents;

    public IncidentSupervisionController(IncidentQueries incidents) {
        this.incidents = incidents;
    }

    @GetMapping
    public IncidentPage list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID driverId,
            @RequestParam(required = false) UUID deliveryId
    ) {
        return incidents.list(new IncidentFilter(page, size, driverId, deliveryId));
    }

    @GetMapping("/{incidentId}")
    public Incident detail(@PathVariable UUID incidentId) {
        return incidents.detail(incidentId);
    }
}

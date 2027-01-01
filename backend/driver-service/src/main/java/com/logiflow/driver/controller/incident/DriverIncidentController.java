package com.logiflow.driver.controller.incident;

import com.logiflow.driver.application.command.incident.ReportIncidentHandler;
import com.logiflow.driver.application.query.IncidentQueries;
import com.logiflow.driver.controller.RequestBodies;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.dto.incident.IncidentPage;
import com.logiflow.driver.dto.incident.IncidentRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

// The token alone identifies the driver.
@RestController
@RequestMapping("/api/drivers/me/incidents")
public class DriverIncidentController {

    private final ReportIncidentHandler report;
    private final IncidentQueries incidents;

    public DriverIncidentController(ReportIncidentHandler report, IncidentQueries incidents) {
        this.report = report;
        this.incidents = incidents;
    }

    @PostMapping(consumes = "application/json")
    public ResponseEntity<Incident> report(
            @RequestHeader("Idempotency-Key") String key, @RequestBody byte[] body,
            JwtAuthenticationToken authentication
    ) {
        Incident incident = report.handle(authentication.getToken().getSubject(),
                RequestBodies.decode(body, IncidentRequest.class)
                        .toCommand(RequestBodies.uuid(key)));

        return ResponseEntity.created(URI.create("/api/drivers/me/incidents/" + incident.id()))
                .body(incident);
    }

    @GetMapping
    public IncidentPage list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID deliveryId,
            JwtAuthenticationToken authentication
    ) {
        return incidents.list(authentication.getToken().getSubject(), page, size, deliveryId);
    }

    @GetMapping("/{incidentId}")
    public Incident detail(
            @PathVariable UUID incidentId, JwtAuthenticationToken authentication
    ) {
        return incidents.detail(authentication.getToken().getSubject(), incidentId);
    }
}

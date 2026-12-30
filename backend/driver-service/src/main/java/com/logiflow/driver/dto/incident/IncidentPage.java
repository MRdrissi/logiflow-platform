package com.logiflow.driver.dto.incident;

import com.logiflow.driver.domain.model.incident.Incident;

import java.util.List;

// Page body of the Driver Service contract, section 6.18.
public record IncidentPage(
        List<Incident> content,
        int page,
        int size,
        long totalElements,
        long totalPages
) {
}

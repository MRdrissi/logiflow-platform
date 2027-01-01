package com.logiflow.driver.application.query;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.incident.IncidentNotFoundException;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.incident.IncidentFilter;
import com.logiflow.driver.domain.repository.incident.IncidentStore;
import com.logiflow.driver.dto.incident.IncidentPage;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class IncidentQueries {

    private final DriverStore drivers;
    private final IncidentStore incidents;

    public IncidentQueries(DriverStore drivers, IncidentStore incidents) {
        this.drivers = drivers;
        this.incidents = incidents;
    }

    // For an administrator, whichever driver reported the incident.
    public Incident detail(UUID incidentId) {
        return incidents.find(incidentId).orElseThrow(IncidentNotFoundException::new);
    }

    public Incident detail(String accountId, UUID incidentId) {

        UUID driverId = driver(accountId);

        return incidents.find(incidentId)
                .filter(incident -> incident.reportedBy().driverId().equals(driverId))
                .orElseThrow(IncidentNotFoundException::new);
    }

    // Only those reported by the driver of this account.
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public IncidentPage list(String accountId, int page, int size, UUID deliveryId) {
        return list(new IncidentFilter(page, size, driver(accountId), deliveryId));
    }

    private UUID driver(String accountId) {
        return drivers.findByAccount(accountId).orElseThrow(DriverNotFoundException::new).id();
    }

    // The total and the page see the same Oracle snapshot, even during a report.
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public IncidentPage list(IncidentFilter filter) {

        long total = incidents.count(filter);
        List<Incident> page = filter.offset() < total ? incidents.search(filter) : List.of();

        return new IncidentPage(page, filter.page(), filter.size(), total,
                (total + filter.size() - 1) / filter.size());
    }
}

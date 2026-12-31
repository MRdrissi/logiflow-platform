package com.logiflow.driver.application.query.history;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.mission.MissionNotFoundException;
import com.logiflow.driver.domain.model.history.HistoryDetail;
import com.logiflow.driver.domain.model.history.HistoryEntry;
import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.history.HistoryFilter;
import com.logiflow.driver.domain.repository.history.HistoryStore;
import com.logiflow.driver.domain.repository.incident.IncidentFilter;
import com.logiflow.driver.domain.repository.incident.IncidentStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.dto.history.HistoryPage;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

// Own activity only. Every read of one answer sees the same Oracle snapshot.
@Service
public class HistoryQueries {

    private final DriverStore drivers;
    private final HistoryStore history;
    private final IncidentStore incidents;
    private final TransferStore transfers;

    public HistoryQueries(
            DriverStore drivers, HistoryStore history, IncidentStore incidents,
            TransferStore transfers
    ) {
        this.drivers = drivers;
        this.history = history;
        this.incidents = incidents;
        this.transfers = transfers;
    }

    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public HistoryPage list(String accountId, HistoryFilter filter) {

        UUID driverId = driverId(accountId);
        long total = history.count(driverId, filter);
        List<HistoryEntry> page = filter.offset() < total
                ? history.search(driverId, filter) : List.of();

        return new HistoryPage(page, filter.page(), filter.size(), total,
                (total + filter.size() - 1) / filter.size());
    }

    // A mission in progress is not in the history: the driver reads it with the missions.
    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public HistoryDetail detail(String accountId, UUID deliveryId) {

        UUID driverId = driverId(accountId);
        HistoryEntry delivery = history.findDelivery(driverId, deliveryId)
                .orElseThrow(MissionNotFoundException::new);
        List<Incident> reported = incidents.search(new IncidentFilter(0, 100, driverId, deliveryId));
        Transfer transfer = transfers.find(driverId, deliveryId)
                .filter(found -> found.receivedAt() != null).orElse(null);

        return HistoryDetail.of(delivery, reported, transfer);
    }

    private UUID driverId(String accountId) {
        return drivers.findByAccount(accountId)
                .orElseThrow(DriverNotFoundException::new).id();
    }
}

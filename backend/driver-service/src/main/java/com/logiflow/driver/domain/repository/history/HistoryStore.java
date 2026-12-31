package com.logiflow.driver.domain.repository.history;

import com.logiflow.driver.domain.model.history.HistoryEntry;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Deliveries and routes that have ended for the driver. As for the missions, only the latest
// assignment of a delivery counts.
public interface HistoryStore {

    // The latest one first.
    List<HistoryEntry> search(UUID driverId, HistoryFilter filter);

    long count(UUID driverId, HistoryFilter filter);

    Optional<HistoryEntry> findDelivery(UUID driverId, UUID deliveryId);
}

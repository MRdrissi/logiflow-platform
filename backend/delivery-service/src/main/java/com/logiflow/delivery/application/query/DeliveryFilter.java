package com.logiflow.delivery.application.query;

import com.logiflow.delivery.domain.model.enums.DeliveryAlert;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record DeliveryFilter(
        int page, int size, Tab tab, String search, Set<DeliveryStatus> statuses,
        Instant createdFrom, Instant createdTo, String clientId, UUID driverId,
        Set<DeliveryAlert> alerts, String sort
) {
    public enum Tab { ALL, ACTIVE, HISTORY }

    public DeliveryFilter {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid page or size");
        }
        if (createdFrom != null && createdTo != null && createdFrom.isAfter(createdTo)) {
            throw new IllegalArgumentException("Reversed creation interval");
        }
        if (!"createdAt,asc".equals(sort) && !"createdAt,desc".equals(sort)) {
            throw new IllegalArgumentException("Invalid creation sort");
        }
        if (clientId != null && clientId.isBlank()) {
            throw new IllegalArgumentException("Empty client filter");
        }
        search = search == null ? "" : search.strip();
        if (search.length() > 400) {
            throw new IllegalArgumentException("Search text is too long");
        }
        statuses = statuses == null ? Set.of() : Set.copyOf(statuses);
        alerts = alerts == null ? Set.of() : Set.copyOf(alerts);
    }
}

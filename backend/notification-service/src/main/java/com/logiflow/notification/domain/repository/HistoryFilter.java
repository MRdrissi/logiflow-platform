package com.logiflow.notification.domain.repository;

import com.logiflow.notification.domain.model.NotificationStatus;

import java.util.UUID;

// A null status or delivery does not filter.
public record HistoryFilter(int page, int size, NotificationStatus status, UUID deliveryId) {

    public HistoryFilter {

        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid page or size");
        }
    }

    public long offset() {
        return (long) page * size;
    }
}

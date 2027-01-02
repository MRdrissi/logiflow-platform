package com.logiflow.notification.controller;

import com.logiflow.notification.domain.model.NotificationStatus;
import com.logiflow.notification.domain.repository.HistoryFilter;
import com.logiflow.notification.dto.HistoryPage;
import com.logiflow.notification.infrastructure.persistence.SendingHistoryStore;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/notifications/history")
public class HistoryController {

    private final SendingHistoryStore history;

    public HistoryController(SendingHistoryStore history) {
        this.history = history;
    }

    @GetMapping
    public HistoryPage list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) NotificationStatus status,
            @RequestParam(required = false) UUID deliveryId
    ) {
        var filter = new HistoryFilter(page, size, status, deliveryId);
        long total = history.count(filter);

        return new HistoryPage(history.search(filter), page, size, total, (total + size - 1) / size);
    }
}

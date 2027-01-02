package com.logiflow.notification.dto;

import com.logiflow.notification.domain.model.SendingHistory;

import java.util.List;

public record HistoryPage(
        List<SendingHistory> content, int page, int size, long totalElements, long totalPages
) {
}

package com.logiflow.driver.dto.history;

import com.logiflow.driver.domain.model.history.HistoryEntry;

import java.util.List;

// Page body of the Driver Service contract, section 6.25.
public record HistoryPage(
        List<HistoryEntry> content, int page, int size, long totalElements, long totalPages
) {
}

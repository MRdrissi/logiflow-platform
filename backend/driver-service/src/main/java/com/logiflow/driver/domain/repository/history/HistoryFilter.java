package com.logiflow.driver.domain.repository.history;

import com.logiflow.driver.domain.model.history.HistoryOutcome;

import java.time.LocalDate;

// The period contains the local days when the operations ended, both included.
// A null day or outcome does not filter.
public record HistoryFilter(
        int page, int size, String search, LocalDate from, LocalDate to, HistoryOutcome outcome
) {

    public HistoryFilter {

        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("Invalid page or size");
        }

        if (outOfRange(from) || outOfRange(to) || from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("Invalid period");
        }

        search = search == null ? "" : search.strip();

        if (search.length() > 100) {
            throw new IllegalArgumentException("Search text is too long");
        }
    }

    public long offset() {
        return (long) page * size;
    }

    // Beyond what the database can store.
    private static boolean outOfRange(LocalDate day) {
        return day != null && (day.getYear() < 1 || day.getYear() > 9998);
    }
}

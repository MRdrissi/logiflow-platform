package com.logiflow.tracking.dto;

import java.time.Instant;
import java.util.List;

// One wrong position never blocks the others of the batch.
public record BatchResult(int accepted, int duplicates, List<Refusal> refused) {

    public record Refusal(Instant measuredAt, Reason reason) {
    }

    public enum Reason {
        IMPOSSIBLE_PLACE,
        MEASURED_IN_FUTURE,
        OUTSIDE_TOUR
    }
}

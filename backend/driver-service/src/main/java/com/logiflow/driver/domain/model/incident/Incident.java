package com.logiflow.driver.domain.model.incident;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// The fields are exactly the Incident body of the Driver Service contract, section 3.
public record Incident(
        UUID id,
        String reference,
        IncidentScope scope,
        IncidentReason reason,
        String description,
        Reporter reportedBy,
        Route route,
        Position position,
        Instant reportedAt,
        // As they were at the time of the report, ordered by delivery reference.
        List<Operation> operations,
        List<Step> timeline
) {

    public record Reporter(UUID driverId, String firstName, String lastName) {
    }

    public record Route(UUID id, String reference) {
    }

    public record Operation(UUID deliveryId, String deliveryReference, boolean parcelOnBoard) {
    }

    // Everything but the type and the time is null when the step does not concern it.
    public record Step(
            IncidentStepType type, Instant occurredAt, UUID deliveryId, StepDriver driver,
            Integer attempt, Instant nextAttemptAt
    ) {
    }

    // The driver who takes over the delivery, or who confirms a transfer.
    public record StepDriver(UUID driverId, String firstName, String lastName) {
    }

    // Rounded like the stored value, so that a repeated report is recognized.
    public record Position(BigDecimal latitude, BigDecimal longitude) {

        public Position {
            latitude = rounded(latitude, 90);
            longitude = rounded(longitude, 180);
        }

        private static BigDecimal rounded(BigDecimal value, int limit) {
            if (value == null || value.abs().compareTo(BigDecimal.valueOf(limit)) > 0) {
                throw new IllegalArgumentException("Invalid position");
            }
            return value.setScale(6, RoundingMode.HALF_UP);
        }
    }
}

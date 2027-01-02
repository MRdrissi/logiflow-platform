package com.logiflow.tracking.domain.model.eta;

import java.time.Instant;
import java.util.UUID;

// A stop that remains to be done. The window is the agreed one: a forecast never changes it.
public record Stop(
        UUID deliveryId, Type type, Place place, Instant startAt, Instant endAt,
        Instant departedAt, Instant reachedAt, boolean interrupted
) {
    public enum Type {
        PICKUP,
        DROP_OFF,
        RETURN
    }

    // No window was agreed for a return, and the meeting after a breakdown has none either.
    public boolean canBeLate() {
        return type != Type.RETURN && !interrupted;
    }
}

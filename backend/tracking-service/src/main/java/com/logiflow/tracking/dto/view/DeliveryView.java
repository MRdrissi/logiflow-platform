package com.logiflow.tracking.dto.view;

import com.logiflow.tracking.domain.model.DeliveryTracking;
import com.logiflow.tracking.domain.model.Position;
import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;
import com.logiflow.tracking.domain.model.eta.TourProgress.Signal;

import java.time.Instant;
import java.util.UUID;

// Only the next stop of this delivery: nothing tells where else the driver goes.
public record DeliveryView(
        UUID deliveryId, DeliveryTracking.Status status, Position position, Signal signal,
        Stop.Type nextStop, Instant estimatedArrivalAt, boolean early, int delayMinutes
) {
    public static DeliveryView of(DeliveryTracking tracking, Signal signal, Arrival next) {
        return new DeliveryView(tracking.deliveryId(), tracking.status(), tracking.position(), signal,
                next == null ? null : next.type(), next == null ? null : next.estimatedArrivalAt(),
                next != null && next.early(), next == null ? 0 : next.delayMinutes());
    }
}

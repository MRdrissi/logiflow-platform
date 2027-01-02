package com.logiflow.tracking.application.live;

import com.logiflow.tracking.application.TrackingQueries;
import com.logiflow.tracking.domain.model.DeliveryTracking;
import com.logiflow.tracking.domain.model.DeliveryTracking.Status;
import com.logiflow.tracking.domain.model.eta.TourProgress;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;
import com.logiflow.tracking.domain.model.eta.TourProgress.Signal;
import com.logiflow.tracking.dto.view.DeliveryView;
import com.logiflow.tracking.infrastructure.persistence.TourStore;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Collection;
import java.util.UUID;

// What each role sees of the forecasts. The access is checked at each call.
@Service
public class LiveQueries {

    private final TrackingQueries tracking;
    private final TourStore tours;
    private final LiveTracking live;
    private final Clock clock;

    public LiveQueries(TrackingQueries tracking, TourStore tours, LiveTracking live, Clock clock) {
        this.tracking = tracking;
        this.tours = tours;
        this.live = live;
        this.clock = clock;
    }

    public Collection<TourProgress> tours() {
        return live.all();
    }

    // Null while the driver has no open tour.
    public TourProgress ownTour(String accountId) {
        return tours.driver(accountId).flatMap(live::of).orElse(null);
    }

    public DeliveryView delivery(UUID deliveryId, String accountId, boolean admin) {
        DeliveryTracking delivery = tracking.delivery(deliveryId, accountId, admin);
        if (delivery.status() != Status.ACTIVE) {
            return DeliveryView.of(delivery, null, null);
        }
        Signal signal = Signal.of(delivery.position(), clock.instant());
        Arrival next = live.all().stream()
                .filter(tour -> tour.interruptedAt() == null)
                .flatMap(tour -> tour.stops().stream())
                .filter(stop -> stop.deliveryId().equals(deliveryId))
                .findFirst().orElse(null);
        return DeliveryView.of(delivery, signal, next);
    }
}

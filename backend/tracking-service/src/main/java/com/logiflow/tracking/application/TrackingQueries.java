package com.logiflow.tracking.application;

import com.logiflow.tracking.domain.TrackingNotFoundException;
import com.logiflow.tracking.domain.model.DeliveryTracking;
import com.logiflow.tracking.domain.model.Tour;
import com.logiflow.tracking.dto.view.TourView;
import com.logiflow.tracking.infrastructure.persistence.DeliveryTrackingStore;
import com.logiflow.tracking.infrastructure.persistence.TourStore;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

@Service
public class TrackingQueries {

    private final TourStore tours;
    private final DeliveryTrackingStore deliveries;
    private final Clock clock;

    public TrackingQueries(TourStore tours, DeliveryTrackingStore deliveries, Clock clock) {
        this.tours = tours;
        this.deliveries = deliveries;
        this.clock = clock;
    }

    // The latest tour, until its deletion.
    public TourView tour(UUID driverId) {
        Tour tour = tours.of(driverId).stream()
                .filter(item -> !item.expired(clock.instant()))
                .findFirst().orElseThrow(TrackingNotFoundException::new);
        return TourView.of(driverId, tour, tours.positions(tour.id()));
    }

    // The delivery of another client does not exist for this one.
    public DeliveryTracking delivery(UUID deliveryId, String accountId, boolean admin) {
        return deliveries.find(deliveryId, admin ? null : accountId)
                .orElseThrow(TrackingNotFoundException::new);
    }
}

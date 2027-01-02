package com.logiflow.tracking.application.live;

import com.logiflow.tracking.domain.model.eta.Stop;
import com.logiflow.tracking.domain.model.eta.TourProgress.Arrival;
import com.logiflow.tracking.infrastructure.messaging.TrackingEventPublisher;
import com.logiflow.tracking.infrastructure.persistence.TourStore;
import com.logiflow.tracking.infrastructure.persistence.route.DelayAlertStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// One alert from five minutes of forecast delay, then one for each five minutes more. It is
// lifted only when the driver is on time again, so that a small change does not repeat it.
@Service
public class DelayAlerts {

    private static final int STEP_MINUTES = 5;

    private final TourStore tours;
    private final DelayAlertStore alerts;
    private final TrackingEventPublisher events;
    private final TransactionOperations transactions;

    public DelayAlerts(
            TourStore tours, DelayAlertStore alerts, TrackingEventPublisher events,
            TransactionOperations transactions
    ) {
        this.tours = tours;
        this.alerts = alerts;
        this.events = events;
        this.transactions = transactions;
    }

    // The stops and the arrivals have the same order.
    public void check(UUID driverId, UUID tourId, List<Stop> stops, List<Arrival> arrivals, Instant now) {
        transactions.executeWithoutResult(status -> {
            tours.lockDriver(driverId);
            for (int i = 0; i < stops.size(); i++) {
                // Without a reliable arrival, or during a breakdown, an open alert stays as it is.
                if (arrivals.get(i).estimatedArrivalAt() != null && !stops.get(i).interrupted()) {
                    check(driverId, tourId, stops.get(i), arrivals.get(i), now);
                }
            }
        });
    }

    private void check(UUID driverId, UUID tourId, Stop stop, Arrival arrival, Instant now) {
        int announced = alerts.level(stop.deliveryId(), stop.type());
        int level = arrival.delayMinutes() / STEP_MINUTES;
        if (level > announced) {
            alerts.raise(stop.deliveryId(), stop.type(), level);
            events.delayForecast(tourId, tours.nextVersion(tourId), driverId, arrival, stop.endAt(), now);
        } else if (announced > 0 && arrival.delayMinutes() == 0) {
            alerts.lift(stop.deliveryId(), stop.type());
            events.delayResolved(tourId, tours.nextVersion(tourId), driverId, arrival, stop.endAt(), now);
        }
    }
}

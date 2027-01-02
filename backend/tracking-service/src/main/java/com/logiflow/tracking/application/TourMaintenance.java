package com.logiflow.tracking.application;

import com.logiflow.tracking.domain.model.Tour;
import com.logiflow.tracking.infrastructure.persistence.TourStore;
import com.logiflow.tracking.infrastructure.persistence.route.DelayAlertStore;
import com.logiflow.tracking.infrastructure.persistence.route.RouteStore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Component
@ConditionalOnProperty(name = "logiflow.tracking.enabled", havingValue = "true")
public class TourMaintenance {

    private static final Logger LOG = LoggerFactory.getLogger(TourMaintenance.class);

    private final TourStore tours;
    private final RouteStore routes;
    private final DelayAlertStore alerts;
    private final TransactionOperations transactions;
    private final Clock clock;

    public TourMaintenance(
            TourStore tours, RouteStore routes, DelayAlertStore alerts,
            TransactionOperations transactions, Clock clock
    ) {
        this.tours = tours;
        this.routes = routes;
        this.alerts = alerts;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${logiflow.tracking.maintenance-interval}",
            fixedDelayString = "${logiflow.tracking.maintenance-interval}")
    public void run() {
        Instant now = clock.instant();
        transactions.executeWithoutResult(status -> tours.endHandedOver(now));
        transactions.executeWithoutResult(status -> {
            alerts.deleteFinished();
            routes.deleteBefore(LocalDate.ofInstant(now.minus(Tour.RETENTION), ZoneOffset.UTC));
        });
        int deleted = transactions.execute(status -> tours.deleteEndedBefore(now.minus(Tour.RETENTION)));
        if (deleted > 0) {
            LOG.info("Expired tours deleted with their positions: count={}", deleted);
        }
    }
}

package com.logiflow.delivery.application.command.quote;

import com.logiflow.delivery.application.idempotency.CommandFingerprint;
import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.domain.service.DeliveryPricing;
import com.logiflow.delivery.domain.service.RouteEstimator;
import com.logiflow.delivery.domain.service.TransportRules;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.UUID;

// Not transactional: no database connection is held while the provider answers.
@Service
public class QuoteDeliveryHandler {

    private final RouteEstimator routeEstimator;
    private final DeliveryQuoteStore quoteStore;
    private final Clock clock;

    public QuoteDeliveryHandler(
            RouteEstimator routeEstimator,
            DeliveryQuoteStore quoteStore,
            Clock clock
    ) {
        this.routeEstimator = routeEstimator;
        this.quoteStore = quoteStore;
        this.clock = clock;
    }

    public DeliveryQuote handle(
            String clientId, DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        TransportRules.checkRequest(pickup, destination, parcel, clock.instant());

        RouteEstimate estimate =
                routeEstimator.estimate(pickup.address(), destination.address());

        TransportRules.checkTrip(pickup, destination, estimate);

        DeliveryQuote quote = new DeliveryQuote(
                UUID.randomUUID(),
                clientId,
                CommandFingerprint.forOrder(pickup, destination, parcel),
                estimate.distanceKm(),
                estimate.durationMinutes(),
                DeliveryPricing.calculate(estimate.distanceKm(), parcel),
                clock.instant(),
                null
        );

        quoteStore.save(quote);

        return quote;
    }
}

package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.exception.quote.QuoteInvalidException;
import com.logiflow.delivery.domain.exception.quote.QuoteMismatchException;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.service.DeliveryPricing;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

// The order is kept as a hash: the quote stores no contact or address.
public record DeliveryQuote(
        UUID id,
        String clientId,
        String orderHash,
        BigDecimal distanceKm,
        int durationMinutes,
        Money price,
        Instant createdAt,
        UUID deliveryId
) {

    private static final Duration VALIDITY = Duration.ofMinutes(15);

    public DeliveryQuote {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(orderHash, "orderHash");
        Objects.requireNonNull(distanceKm, "distanceKm");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    // The delivery ID stays null until the quote is used.
    public boolean used() {
        return deliveryId != null;
    }

    public void checkUsableFor(
            String actorId, String confirmedOrderHash, Parcel parcel, Instant now
    ) {
        if (!clientId.equals(actorId) || used()
                || !now.isBefore(createdAt.plus(VALIDITY))) {
            throw new QuoteInvalidException();
        }

        // A tariff change after the quote also requires a new confirmation.
        if (!orderHash.equals(confirmedOrderHash)
                || !price.equals(DeliveryPricing.calculate(distanceKm, parcel))) {
            throw new QuoteMismatchException();
        }
    }
}

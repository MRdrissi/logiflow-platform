package com.logiflow.delivery.dto.quote;

import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.Money;

import java.math.BigDecimal;
import java.util.UUID;

public record QuoteResponse(
        UUID quoteId,
        Money price,
        BigDecimal distanceKm,
        int estimatedDurationMinutes
) {

    public static QuoteResponse from(DeliveryQuote quote) {
        return new QuoteResponse(
                quote.id(), quote.price(), quote.distanceKm(), quote.durationMinutes());
    }
}

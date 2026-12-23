package com.logiflow.delivery.domain;

import com.logiflow.delivery.application.idempotency.CommandFingerprint;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.exception.QuoteInvalidException;
import com.logiflow.delivery.domain.exception.QuoteMismatchException;
import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryQuoteTest {

    private static final Instant NOON = Instant.parse("2027-01-10T12:00:00Z");

    private static final CreateDelivery COMMAND =
            createCommand(UUID.randomUUID(), "client", PICKUP, DESTINATION, PARCEL);

    private static final DeliveryQuote QUOTE = quoteFor(COMMAND, NOON);

    private static void use(DeliveryQuote quote, String actorId, Parcel parcel, Instant now) {
        quote.checkUsableFor(actorId,
                CommandFingerprint.forOrder(PICKUP, DESTINATION, parcel), parcel, now);
    }

    @Test
    void expiresExactlyFifteenMinutesAfterCreation() {
        assertDoesNotThrow(() ->
                use(QUOTE, "client", PARCEL, Instant.parse("2027-01-10T12:14:59Z")));
        assertThrows(QuoteInvalidException.class, () ->
                use(QUOTE, "client", PARCEL, Instant.parse("2027-01-10T12:15:00Z")));
    }

    @Test
    void refusesAnotherClientAndASecondUse() {
        DeliveryQuote used = new DeliveryQuote(QUOTE.id(), QUOTE.clientId(), QUOTE.orderHash(),
                QUOTE.distanceKm(), QUOTE.durationMinutes(), QUOTE.price(), NOON,
                UUID.randomUUID());

        assertThrows(QuoteInvalidException.class, () -> use(QUOTE, "other", PARCEL, NOON));
        assertThrows(QuoteInvalidException.class, () -> use(used, "client", PARCEL, NOON));
    }

    @Test
    void refusesAChangedOrder() {
        assertThrows(QuoteMismatchException.class, () ->
                use(QUOTE, "client", parcel("0.600"), NOON));
    }

    @Test
    void refusesAPriceThatNoLongerMatchesTheTariff() {
        DeliveryQuote oldTariff = new DeliveryQuote(QUOTE.id(), QUOTE.clientId(),
                QUOTE.orderHash(), QUOTE.distanceKm(), QUOTE.durationMinutes(),
                Money.mad(new BigDecimal("30")), NOON, null);

        assertThrows(QuoteMismatchException.class, () ->
                use(oldTariff, "client", PARCEL, NOON));
    }
}

package com.logiflow.delivery.application.command.quote;

import com.logiflow.delivery.domain.exception.routing.DeliveryNotFeasibleException;
import com.logiflow.delivery.domain.exception.routing.RoutingServiceUnavailableException;
import com.logiflow.delivery.domain.exception.validation.InvalidTimeWindowException;
import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.domain.service.RouteEstimator;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class QuoteDeliveryHandlerTest {

    private static final Instant NOW = Instant.parse("2027-01-10T12:00:00Z");

    private final RouteEstimator routes = mock(RouteEstimator.class);
    private final DeliveryQuoteStore quotes = mock(DeliveryQuoteStore.class);

    private QuoteDeliveryHandler handlerAt(Instant now) {
        return new QuoteDeliveryHandler(routes, quotes, Clock.fixed(now, ZoneOffset.UTC));
    }

    private void tripLasting(int minutes) {
        when(routes.estimate(PICKUP.address(), DESTINATION.address())).thenReturn(
                new RouteEstimate(PICKUP.address(), DESTINATION.address(),
                        new BigDecimal("6.4"), minutes));
    }

    @Test
    void pricesAndStoresAnUnusedQuote() {
        tripLasting(24);

        DeliveryQuote quote = handlerAt(NOW).handle("client", PICKUP, DESTINATION, PARCEL);

        assertEquals("client", quote.clientId());
        assertEquals(PRICE, quote.price());
        assertEquals(24, quote.durationMinutes());
        assertEquals(NOW, quote.createdAt());
        assertFalse(quote.used());
        verify(quotes).save(quote);
    }

    @Test
    void doesNotCallTheProviderForAnImpossibleRequest() {
        assertThrows(InvalidTimeWindowException.class, () ->
                handlerAt(PICKUP.timeWindow().endAt())
                        .handle("client", PICKUP, DESTINATION, PARCEL));

        verifyNoInteractions(routes, quotes);
    }

    @Test
    void storesNothingWhenTheTripIsRefused() {
        tripLasting(91);

        assertThrows(DeliveryNotFeasibleException.class, () ->
                handlerAt(NOW).handle("client", PICKUP, DESTINATION, PARCEL));

        verifyNoInteractions(quotes);
    }

    @Test
    void storesNothingWhenTheProviderFails() {
        when(routes.estimate(any(), any()))
                .thenThrow(new RoutingServiceUnavailableException("Timeout"));

        assertThrows(RoutingServiceUnavailableException.class, () ->
                handlerAt(NOW).handle("client", PICKUP, DESTINATION, PARCEL));

        verifyNoInteractions(quotes);
    }
}

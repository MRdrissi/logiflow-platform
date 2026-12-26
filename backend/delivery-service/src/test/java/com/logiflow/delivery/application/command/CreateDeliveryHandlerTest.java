package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.command.quote.QuoteDeliveryHandler;
import com.logiflow.delivery.application.idempotency.CommandIdempotency;
import com.logiflow.delivery.application.idempotency.receipt.CommandReceipt;
import com.logiflow.delivery.application.idempotency.receipt.CommandReceiptStore;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.exception.quote.QuoteInvalidException;
import com.logiflow.delivery.domain.exception.quote.QuoteMismatchException;
import com.logiflow.delivery.domain.exception.validation.InvalidTimeWindowException;
import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.Parcel;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint;
import com.logiflow.delivery.domain.model.valueobjects.location.DeliveryPoint.TimeWindow;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.domain.service.RouteEstimator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// From a real quote to its confirmation, with a simulated provider and no database.
class CreateDeliveryHandlerTest {

    private static final Instant QUOTED_AT =
            PICKUP.timeWindow().startAt().minus(Duration.ofMinutes(5));

    private final RouteEstimator routes = mock(RouteEstimator.class);
    private final DeliveryQuoteStore quotes = mock(DeliveryQuoteStore.class);
    private final DeliveryEventStore events = mock(DeliveryEventStore.class);
    private final CommandReceiptStore receipts = mock(CommandReceiptStore.class);

    private DeliveryQuote quote() {
        when(routes.estimate(any(), any())).thenReturn(new RouteEstimate(
                PICKUP.address(), DESTINATION.address(), new BigDecimal("6.4"), 24));

        DeliveryQuote quote = new QuoteDeliveryHandler(routes, quotes, clockAt(QUOTED_AT))
                .handle("client", PICKUP, DESTINATION, PARCEL);

        when(quotes.findForUpdate(quote.id())).thenReturn(Optional.of(quote));

        return quote;
    }

    private CreateDeliveryHandler handlerAt(Instant now) {
        return new CreateDeliveryHandler(events, new CommandIdempotency(receipts, events),
                createdAt -> REFERENCE, quotes, clockAt(now));
    }

    private static Clock clockAt(Instant now) {
        return Clock.fixed(now, ZoneOffset.UTC);
    }

    private static CreateDelivery confirm(
            DeliveryQuote quote, String actorId,
            DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        return new CreateDelivery(
                UUID.randomUUID(), actorId, quote.id(), pickup, destination, parcel);
    }

    private void assertNothingCreated() {
        verify(events, never()).append(any());
        verify(quotes, never()).markUsed(any(), any());
    }

    @Test
    void createsOneDeliveryAtTheQuotedPriceWhenSubmittedTwice() {
        DeliveryQuote quote = quote();
        CreateDelivery command = confirm(quote, "client", PICKUP, DESTINATION, PARCEL);
        when(receipts.tryReserve(any())).thenReturn(true, false);

        CommandResult first = handlerAt(QUOTED_AT).handle(command);

        ArgumentCaptor<CommandReceipt> receipt = ArgumentCaptor.forClass(CommandReceipt.class);
        verify(receipts).tryReserve(receipt.capture());
        when(receipts.find("client", command.commandId()))
                .thenReturn(Optional.of(receipt.getValue()));
        when(events.loadAtVersion(first.delivery().id(), 1))
                .thenReturn(Optional.of(first.delivery()));

        CommandResult second = handlerAt(QUOTED_AT).handle(command);

        assertEquals(PRICE, first.delivery().price());
        assertTrue(second.replayed());
        assertEquals(first.delivery().id(), second.delivery().id());
        verify(events, times(1)).append(any(DeliveryCreated.class));
        verify(quotes, times(1)).markUsed(quote.id(), first.delivery().id());
        // The stored trip is reused at confirmation.
        verify(routes, times(1)).estimate(any(), any());
    }

    static Stream<Arguments> changedOrders() {
        return Stream.of(
                Arguments.of("pickup moved", moved(PICKUP), DESTINATION, PARCEL),
                Arguments.of("destination moved", PICKUP, moved(DESTINATION), PARCEL),
                Arguments.of("later pickup", later(PICKUP), DESTINATION, PARCEL),
                Arguments.of("later destination", PICKUP, later(DESTINATION), PARCEL),
                Arguments.of("heavier parcel", PICKUP, DESTINATION, parcel("0.600"))
        );
    }

    // Same street and city: only the point selected on the map changes.
    private static DeliveryPoint moved(DeliveryPoint point) {
        Address address = point.address();

        return new DeliveryPoint(point.contact(), new Address(
                address.street(), address.city(), address.postalCode(), address.countryCode(),
                address.latitude().add(new BigDecimal("0.01")), address.longitude()),
                point.timeWindow(), point.instructions());
    }

    private static DeliveryPoint later(DeliveryPoint point) {
        Duration shift = Duration.ofMinutes(15);

        return new DeliveryPoint(point.contact(), point.address(), new TimeWindow(
                point.timeWindow().startAt().plus(shift),
                point.timeWindow().endAt().plus(shift)), point.instructions());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changedOrders")
    void refusesAnOrderChangedAfterItsQuote(
            String change, DeliveryPoint pickup, DeliveryPoint destination, Parcel parcel
    ) {
        CreateDelivery command = confirm(quote(), "client", pickup, destination, parcel);
        when(receipts.tryReserve(any())).thenReturn(true);

        assertThrows(QuoteMismatchException.class, () ->
                handlerAt(QUOTED_AT).handle(command));

        assertNothingCreated();
    }

    @Test
    void refusesThePastPickupOfAStillValidQuote() {
        CreateDelivery command = confirm(quote(), "client", PICKUP, DESTINATION, PARCEL);
        when(receipts.tryReserve(any())).thenReturn(true);

        assertThrows(InvalidTimeWindowException.class, () ->
                handlerAt(QUOTED_AT.plus(Duration.ofMinutes(6))).handle(command));

        assertNothingCreated();
    }

    @Test
    void refusesAnotherClientsQuote() {
        CreateDelivery command = confirm(quote(), "other", PICKUP, DESTINATION, PARCEL);
        when(receipts.tryReserve(any())).thenReturn(true);

        assertThrows(QuoteInvalidException.class, () ->
                handlerAt(QUOTED_AT).handle(command));

        assertNothingCreated();
    }
}

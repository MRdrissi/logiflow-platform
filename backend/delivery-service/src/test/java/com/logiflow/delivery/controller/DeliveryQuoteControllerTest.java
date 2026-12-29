package com.logiflow.delivery.controller;

import com.logiflow.delivery.application.command.quote.QuoteDeliveryHandler;
import com.logiflow.delivery.controller.error.ApiExceptionHandler;
import com.logiflow.delivery.domain.exception.quote.QuoteInvalidException;
import com.logiflow.delivery.domain.exception.quote.QuoteMismatchException;
import com.logiflow.delivery.domain.exception.routing.AddressNotResolvedException;
import com.logiflow.delivery.domain.exception.routing.DeliveryNotFeasibleException;
import com.logiflow.delivery.domain.exception.routing.RoutingServiceUnavailableException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Stream;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DeliveryQuoteControllerTest {

    private static final Instant NOW = Instant.parse("2027-01-10T12:00:00Z");

    private final QuoteDeliveryHandler handler = mock(QuoteDeliveryHandler.class);

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new DeliveryQuoteController(handler))
            .setControllerAdvice(new ApiExceptionHandler(Clock.fixed(NOW, ZoneOffset.UTC)))
            .build();

    private ResultActions postQuote(String body) throws Exception {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").subject("client").build();

        return mvc.perform(post("/api/deliveries/quote")
                .principal(new JwtAuthenticationToken(jwt))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void returnsTheQuoteOfTheAuthenticatedClient() throws Exception {
        when(handler.handle("client", PICKUP, DESTINATION, PARCEL)).thenReturn(quoteFor(
                createCommand(UUID.randomUUID(), "client", PICKUP, DESTINATION, PARCEL), NOW));

        postQuote(QUOTE_REQUEST)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$.quoteId").value(QUOTE_ID.toString()))
                .andExpect(jsonPath("$.price.amount").value(35.0))
                .andExpect(jsonPath("$.price.currency").value("MAD"))
                .andExpect(jsonPath("$.distanceKm").value(6.4))
                .andExpect(jsonPath("$.estimatedDurationMinutes").value(24));
    }

    // Each row replaces one part of a valid body.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "\"fragile\": false | \"fragile\": null | VALIDATION_ERROR",
            "\"parcel\" | \"other\" | VALIDATION_ERROR",
            "2099-01-11T09:45:00Z | tomorrow | VALIDATION_ERROR",
            "2099-01-11T09:45:00Z | 2099-01-11T09:44:00Z | INVALID_TIME_WINDOW",
            "\"heightCm\": 2 | \"heightCm\": 0 | INVALID_PARCEL_DIMENSIONS"
    })
    void refusesInvalidInput(String valid, String invalid, String code) throws Exception {
        postQuote(QUOTE_REQUEST.replace(valid, invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(code));

        verifyNoInteractions(handler);
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(new AddressNotResolvedException("pickup"),
                        422, "ADDRESS_NOT_RESOLVED"),
                Arguments.of(new DeliveryNotFeasibleException("Too heavy"),
                        422, "DELIVERY_NOT_FEASIBLE"),
                Arguments.of(new QuoteInvalidException(), 409, "QUOTE_INVALID"),
                Arguments.of(new QuoteMismatchException(), 409, "QUOTE_MISMATCH"),
                Arguments.of(new RoutingServiceUnavailableException("Timeout"),
                        503, "ROUTING_SERVICE_UNAVAILABLE"),
                Arguments.of(new IllegalStateException("internal detail"),
                        500, "INTERNAL_ERROR")
        );
    }

    @ParameterizedTest
    @MethodSource("failures")
    void mapsFailuresToContractErrors(
            RuntimeException failure, int status, String code
    ) throws Exception {
        when(handler.handle(any(), any(), any(), any())).thenThrow(failure);

        postQuote(QUOTE_REQUEST)
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.path").value("/api/deliveries/quote"))
                .andExpect(jsonPath("$.timestamp").value("2027-01-10T12:00:00Z"));
    }

    @Test
    void hidesInternalDetails() throws Exception {
        when(handler.handle(any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("internal detail"));

        postQuote(QUOTE_REQUEST)
                .andExpect(jsonPath("$.message").value("An unexpected error occurred."));
    }
}

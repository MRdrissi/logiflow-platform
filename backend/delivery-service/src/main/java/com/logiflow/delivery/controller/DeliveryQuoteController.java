package com.logiflow.delivery.controller;

import com.logiflow.delivery.application.command.quote.QuoteDeliveryHandler;
import com.logiflow.delivery.dto.quote.QuoteRequest;
import com.logiflow.delivery.dto.quote.QuoteResponse;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/deliveries/quote")
public class DeliveryQuoteController {

    private final QuoteDeliveryHandler handler;

    public DeliveryQuoteController(QuoteDeliveryHandler handler) {
        this.handler = handler;
    }

    @PostMapping
    public QuoteResponse quote(
            @RequestBody QuoteRequest request, JwtAuthenticationToken authentication
    ) {
        if (request.pickup() == null || request.destination() == null
                || request.parcel() == null) {
            throw new IllegalArgumentException("Pickup, destination and parcel are required");
        }

        return QuoteResponse.from(handler.handle(
                authentication.getToken().getSubject(),
                request.pickup().toDomain(),
                request.destination().toDomain(),
                request.parcel().toDomain()));
    }
}
